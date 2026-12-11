package dev.doona.android.vpn

import dev.doona.android.honk.NativeResponse
import org.junit.Assert.assertEquals
import org.junit.Test

/** The core looks these members up by name and JNI descriptor, so a changed type fails only on a device. */
class JniDescriptorsTest {
    @Test
    fun nativeResponseIsBuiltFromAnIntAStringAndALong() {
        // "(ILjava/lang/String;J)V"
        NativeResponse::class.java.getConstructor(Int::class.javaPrimitiveType, String::class.java, Long::class.javaPrimitiveType)
    }

    @Test
    fun apiTakesThreeStringsAndAMapAndReturnsANativeResponse() {
        val string = String::class.java
        val api = NativeCore::class.java.getDeclaredMethod("api", string, string, string, Map::class.java)
        assertEquals(NativeResponse::class.java, api.returnType)
    }

    @Test
    fun protectTakesAnIntAndReturnsABoolean() {
        // "(I)Z"
        val protect = SocketProtector::class.java.getMethod("protect", Int::class.javaPrimitiveType)
        assertEquals(Boolean::class.javaPrimitiveType, protect.returnType)
    }

    @Test
    fun ownerTakesAnIntAndTwoStringsAndReturnsAnInt() {
        // "(ILjava/lang/String;Ljava/lang/String;)I"
        val string = String::class.java
        val owner = ConnectionOwners::class.java.getMethod("owner", Int::class.javaPrimitiveType, string, string)
        assertEquals(Int::class.javaPrimitiveType, owner.returnType)
    }

    @Test
    fun theTunnelExportsTakeAndReturnWhatHonksSymbolsDeclare() {
        val string = String::class.java
        val int = Int::class.javaPrimitiveType
        val core = NativeCore::class.java
        // "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;I)Ljava/lang/String;"
        assertEquals(string, core.getDeclaredMethod("open", string, string, string, int).returnType)
        // "()Ljava/lang/String;"
        assertEquals(string, core.getDeclaredMethod("state").returnType)
        // "(IILjava/lang/String;ZLdev/doona/android/vpn/SocketProtector;Ldev/doona/android/vpn/ConnectionOwners;)Ljava/lang/String;"
        val boolean = Boolean::class.javaPrimitiveType
        val owners = ConnectionOwners::class.java
        assertEquals(string, core.getDeclaredMethod("startTunnel", int, int, string, boolean, SocketProtector::class.java, owners).returnType)
        // "()Ljava/lang/String;"
        assertEquals(string, core.getDeclaredMethod("stopTunnel").returnType)
        assertEquals(string, core.getDeclaredMethod("tunnelExit").returnType)
        assertEquals(Void.TYPE, core.getDeclaredMethod("sampleTraffic", Boolean::class.javaPrimitiveType).returnType)
        assertEquals(string, core.getDeclaredMethod("awaitTunnelFailure", Long::class.javaPrimitiveType).returnType)
        // "(Ljava/lang/String;)V"
        assertEquals(Void.TYPE, core.getDeclaredMethod("networkChanged", string).returnType)
    }

    @Test
    fun validGeoAssetTakesAStringAndReturnsABoolean() {
        val method = NativeCore::class.java.getDeclaredMethod("validGeoAsset", String::class.java)
        assertEquals(Boolean::class.javaPrimitiveType, method.returnType)
        assertEquals(false, java.lang.reflect.Modifier.isStatic(method.modifiers))
    }

    @Test
    fun theExportsAreNativeMembersOfNativeCore() {
        val names = NativeCore::class.java.declaredMethods.filter { java.lang.reflect.Modifier.isNative(it.modifiers) }.map { it.name }.toSet()
        assertEquals(setOf("open", "state", "startTunnel", "stopTunnel", "tunnelExit", "networkChanged", "api", "awaitTunnelFailure", "sampleTraffic", "streamOpen", "streamNext", "streamClose", "validGeoAsset", "daeHttpOriginsJson"), names)
    }
}
