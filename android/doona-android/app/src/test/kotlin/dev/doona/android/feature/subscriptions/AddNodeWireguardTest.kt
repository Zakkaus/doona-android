package dev.doona.android.feature.subscriptions

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.Base64

/** A WireGuard .conf typed, pasted, scanned or imported into 新增節點's field. */
@OptIn(ExperimentalCoroutinesApi::class)
class AddNodeWireguardTest {
    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.model(honk: InlineHonk = InlineHonk(), clipboard: ClipboardLinks = HeldClipboard()) =
        AddNodeViewModel(honk, clipboard, this + UnconfinedTestDispatcher(testScheduler), UnconfinedTestDispatcher(testScheduler)).also { vm ->
            vm.load()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        }

    private val AddNodeViewModel.sheet get() = uiState.value.sheet!!

    @Test
    fun aConfTypedByHandStaysAsTypedAndIsAddedWhole() = runTest {
        val honk = InlineHonk()
        val vm = model(honk)
        vm.open()
        for (end in 1..CONF.length) vm.edit(CONF.take(end))
        val split = CONF.replace("0.0.0.0/0, ::/0", "0.0.0.0/0\nAllowedIPs = ::/0")
        vm.edit(split)
        assertEquals(split, vm.sheet.text)
        assertEquals(RvAddNodeCheck.One("node-1"), vm.sheet.check)
        vm.add()
        assertEquals(listOf(wireguardLink(CONF)), honk.links)
    }

    @Test
    fun pastedConfsStayAsTextAndCheckPreviewAndAddReadTheirLinks() = runTest {
        val honk = InlineHonk()
        val vm = model(honk, HeldClipboard("hello\n$CONF\n$OTHER"))
        vm.open()
        vm.edit(TOKYO)
        vm.paste()
        assertEquals("$TOKYO\nhello\n$CONF\n$OTHER", vm.sheet.text)
        assertEquals(RvAddNodeCheck.Many(3, RvSkipped(notLink = listOf(2))), vm.sheet.check)
        advanceUntilIdle()
        assertEquals(RvLinkPreview("Tokyo", importable = 3, skipped = 1, line = 2, code = "unknown-protocol"), vm.sheet.preview)
        vm.add()
        assertEquals(listOf(TOKYO, wireguardLink(CONF), wireguardLink(OTHER)), honk.links)
        assertEquals(listOf("Tokyo", "node-1", "node-2"), vm.uiState.value.nodes.map { it.name })
    }

    @Test
    fun aScannedConfBecomesItsLink() = runTest {
        val vm = model()
        vm.open()
        assertNull(vm.scanned(CONF))
        assertEquals(wireguardLink(CONF), vm.sheet.text)
        assertNull(vm.sheet.scanProblem)
    }

    @Test
    fun anImportedConfTakesTheFilesNameAndOtherTextIsPasted() = runTest {
        val vm = model()
        vm.open()
        vm.importFile({ "office.conf" }) { CONF.byteInputStream() }
        assertEquals(wireguardLink(CONF, "office"), vm.sheet.text)
        assertEquals(RvAddNodeCheck.One("office"), vm.sheet.check)
        vm.importFile({ "links.txt" }) { "$TOKYO\n".byteInputStream() }
        assertEquals("${wireguardLink(CONF, "office")}\n$TOKYO", vm.sheet.text)
    }

    @Test
    fun aFileTooLargeOrUnreadableIsSaidInTheSheet() = runTest {
        val vm = model()
        vm.open()
        vm.importFile({ "big.conf" }) { ByteArray(64 * 1024 + 1) { 'a'.code.toByte() }.inputStream() }
        assertEquals(RvScanProblem.File, vm.sheet.scanProblem)
        assertEquals("", vm.sheet.text)
        vm.dismissScanProblem()
        vm.importFile({ "gone.conf" }) { throw IOException() }
        assertEquals(RvScanProblem.File, vm.sheet.scanProblem)
    }

    private companion object {
        const val TOKYO = "vless://b831381d-6324-4d53-ad4f-8cda48b30811@203.0.113.24:443?security=reality&type=tcp#Tokyo"
        val CONF = "[Interface]\nPrivateKey = ${key(1)}\nAddress = 10.0.0.2/32\n" +
            "[Peer]\nPublicKey = ${key(2)}\nEndpoint = 203.0.113.9:51820\nAllowedIPs = 0.0.0.0/0, ::/0"
        val OTHER = CONF.replace("10.0.0.2/32", "10.0.0.3/32")

        fun key(byte: Byte): String = Base64.getEncoder().encodeToString(ByteArray(32) { byte })
    }
}
