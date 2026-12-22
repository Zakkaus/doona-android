package dev.doona.android.report

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.attribute.BasicFileAttributes

/**
 * The crash files the core and the app share, in the core's `dataDir/crash` (core-api.md, `diagnostics`). A file is
 * `<n>.txt`, `n` a millisecond time of 13 digits ([MIN_NUMBER], [MAX_NUMBER]) above every number a crash file had:
 * above the files present and above the mark [clear] saves in `.core.mark` when it removes them. A file holds at
 * most [MAX_BYTES], and the directory keeps the newest [MAX_FILES]. The core writes its own (`crash.rs`); the app writes
 * one from its uncaught-exception handler ([CrashCapture]), with [clock] for the name.
 *
 * Both writers hold the directory's lock (`.lock`, `crash_dir.rs`) while they remove leftover parts, take a number,
 * write and sync `<n>.part-app` or `<n>.part-core`, make room and rename the part to `<n>.txt`. No empty or partial
 * file has a crash file's name, and no name is taken twice. Both use a rename rather than a hard
 * link: SELinux forbids apps to make one (AOSP `app_neverallows.te`). The app takes the lock with `FileChannel.lock`, a
 * traditional fcntl lock; the core takes an open file description lock, which conflicts with it within one process too.
 * The app's lock belongs to the process, so its threads take turns on [PROCESS] first: the JVM refuses a second lock on
 * the file in one process, and closing any descriptor of the file drops the one held.
 */
class CrashFiles(locate: () -> File, private val clock: () -> Long = System::currentTimeMillis) {
    constructor(dir: File, clock: () -> Long = System::currentTimeMillis) : this({ dir }, clock)

    /** The directory, found on first use: the app's directories are made when first asked for, which is disk work. */
    val dir: File by lazy(locate)

    /** For the tests: called between the steps of a write. One that throws ends the write there, as a kill would. */
    internal var step: (Step) -> Unit = {}

    internal enum class Step { Written, Trimmed }

    /**
     * The crash files present, oldest first, after trimming to [MAX_FILES]. Waits for the directory's lock as [write] does.
     */
    @Throws(IOException::class)
    fun list(): List<File> = locked { trimmed() }.map { it.file }

    /** The highest number a crash file present has; 0 with none. */
    @Throws(IOException::class)
    fun newest(): Long = list().lastOrNull()?.let { number(it.name) } ?: 0

    /** The crash file [name] as it is now, at most [MAX_BYTES] of it; null when it is no crash file's name, is gone or is empty. */
    fun read(name: String): ByteArray? {
        if (number(name) == null) return null
        return try {
            File(dir, name).inputStream().use { input ->
                val buffer = ByteArray(MAX_BYTES)
                var filled = 0
                while (filled < MAX_BYTES) {
                    val read = input.read(buffer, filled, MAX_BYTES - filled)
                    if (read < 0) break
                    filled += read
                }
                buffer.copyOf(filled).takeIf { filled > 0 }
            }
        } catch (_: IOException) {
            null
        }
    }

    /**
     * Saves [text] as a new crash file and returns its name, or null when it could not: the disk refused, an old file
     * would not go, or no number is left. Waits for the directory's lock, as long as the core holds it.
     */
    fun write(text: String): String? = try {
        locked { publish(capped(text)) }
    } catch (_: IOException) {
        null
    }

    /**
     * Removes the files in [names] numbered at or below [mark], the newest number in the listing used for export.
     * Under the directory's lock, first save the higher of the newest number present and the previously saved mark
     * so no writer reuses a cleared name. Then remove the oldest files past [MAX_FILES] and the named files.
     * Missing files are skipped. Returns false on failure or if [mark] exceeds both the newest number and the saved mark.
     */
    fun clear(names: List<String>, mark: Long): Boolean = try {
        locked {
            val named = named(dir.listFiles() ?: throw IOException("not listed"))
            val kept = maxOf(savedMark(), named.lastOrNull()?.number ?: 0)
            if (mark > kept) return@locked false
            saveMark(kept)
            named.dropLast(MAX_FILES).forEach { it.file.delete() }
            for (name in names) {
                if ((number(name) ?: continue) > mark) continue
                val file = File(dir, name)
                if (!file.delete() && file.exists()) throw IOException("not removed")
            }
            true
        }
    } catch (_: IOException) {
        false
    }

    /** Removes parts left by interrupted writes and the oldest files past [MAX_FILES]. Reads the disk. */
    fun sweep() {
        try {
            locked { trimmed() }
        } catch (_: IOException) {
            // Tried again by the next write.
        }
    }

    /**
     * Under the lock. The number is one past the mark and every name present, or the time if later, and at least
     * [MIN_NUMBER]: a clock set back cannot give an earlier name. A mark or directory that cannot be read stops the
     * write, since the number could come out too low.
     */
    private fun publish(bytes: ByteArray): String? {
        val mark = savedMark()
        val named = named(dir.listFiles() ?: throw IOException("not listed"))
        val newest = named.lastOrNull()?.number ?: 0
        val at = maxOf(maxOf(mark, newest) + 1, clock(), MIN_NUMBER)
        if (at > MAX_NUMBER) return null
        val part = File(dir, "$at$PART")
        try {
            FileOutputStream(part).use {
                it.write(bytes)
                it.fd.sync()
            }
            step(Step.Written)
            trim(named.map { it.file }, room = 1)
            step(Step.Trimmed)
            if (!part.renameTo(File(dir, "$at.txt"))) throw IOException("not renamed")
        } catch (e: IOException) {
            part.delete()
            throw e
        }
        return "$at.txt"
    }

    /** Under the lock: the crash files, oldest first, after removing the oldest past [MAX_FILES]; one that will not go stops it. */
    private fun trimmed(): List<Named> {
        val present = named(dir.listFiles() ?: throw IOException("not listed"))
        trim(present.map { it.file }, room = 0)
        return present.takeLast(MAX_FILES)
    }

    /**
     * Removes the oldest of [present] until [room] more leave [MAX_FILES]. One that will not go stops the write,
     * the listing or the sweep: a write would leave six.
     */
    private fun trim(present: List<File>, room: Int) {
        for (old in present.take((present.size + room - MAX_FILES).coerceAtLeast(0))) {
            if (!old.delete() && old.exists()) throw IOException("not removed")
        }
    }

    /** Runs [block] holding the directory's lock, after removing every part an ended write left: no write is running. */
    private fun <T> locked(block: () -> T): T = synchronized(PROCESS) {
        dir.mkdirs()
        RandomAccessFile(File(dir, LOCK), "rw").use { lock ->
            lock.channel.lock()
            dir.listFiles { file -> isLeftOver(file.name) }.orEmpty().forEach { it.delete() }
            block()
        }
    }

    /**
     * The mark the last clear saved: 0 only when none ever saved one. One that cannot be read, or holds no
     * number up to [MAX_NUMBER], is an [IOException]: read as 0, it could give a cleared name again.
     */
    private fun savedMark(): Long {
        val text = try {
            Files.readAllBytes(File(dir, MARK).toPath()).decodeToString()
        } catch (_: NoSuchFileException) {
            return 0
        }
        return text.trim().toLongOrNull()?.takeIf { it in 0..MAX_NUMBER } ?: throw IOException("no mark")
    }

    /** Under the lock: saves [mark] in `.core.mark`, written under a part name and synced first. */
    private fun saveMark(mark: Long) {
        val part = File(dir, MARK + PART)
        try {
            FileOutputStream(part).use {
                it.write(mark.toString().toByteArray())
                it.fd.sync()
            }
            if (!part.renameTo(File(dir, MARK))) throw IOException("not renamed")
        } catch (e: IOException) {
            part.delete()
            throw e
        }
    }

    /** A crash file and the number in its name. */
    private class Named(val number: Long, val file: File)

    companion object {
        const val MAX_FILES = 5
        const val MAX_BYTES = 64 * 1024

        /** A 13-digit millisecond time, until the year 2286; the core takes no larger number. */
        const val MAX_NUMBER = 9_999_999_999_999L

        /** The smallest 13-digit number, for a clock set before September 2001. */
        const val MIN_NUMBER = 1_000_000_000_000L

        /** The app's file in progress is `<n>.part-app`, the core's `<n>.part-core`. */
        private const val PART = ".part-app"
        private const val LOCK = ".lock"
        private const val MARK = ".core.mark"
        private const val DIGITS = 13

        /** Taken before the directory's lock, by every thread of the process. */
        private val PROCESS = Any()

        /**
         * The crash files in [files], oldest first. Unreadable attributes cause an [IOException]; a file gone
         * meanwhile is passed over.
         */
        private fun named(files: Array<out File>): List<Named> = files.mapNotNull { file ->
            val number = number(file.name) ?: return@mapNotNull null
            val attributes = try {
                Files.readAttributes(file.toPath(), BasicFileAttributes::class.java)
            } catch (_: NoSuchFileException) {
                return@mapNotNull null
            }
            Named(number, file).takeIf { attributes.isRegularFile }
        }.sortedBy { it.number }

        /** A part left by an interrupted write. */
        private fun isLeftOver(name: String) = ".part-" in name

        /** The number a crash file's name holds, or null when [name] is no crash file's: `<digits>.txt`, at most [MAX_NUMBER]. */
        fun number(name: String): Long? {
            val digits = name.removeSuffix(".txt")
            if (digits == name || digits.isEmpty() || digits.length > DIGITS || !digits.all { it in '0'..'9' }) return null
            return digits.toLong().takeIf { it <= MAX_NUMBER }
        }

        /** [text] as UTF-8, cut to [MAX_BYTES] at the start of a character. */
        internal fun capped(text: String): ByteArray {
            val bytes = text.toByteArray()
            if (bytes.size <= MAX_BYTES) return bytes
            var end = MAX_BYTES
            // A byte 10xxxxxx continues a character; cut before the byte that starts it.
            while (end > 0 && bytes[end].toInt() and CONTINUATION_MASK == CONTINUATION) end--
            return bytes.copyOf(end)
        }

        private const val CONTINUATION_MASK = 0xC0
        private const val CONTINUATION = 0x80
    }
}
