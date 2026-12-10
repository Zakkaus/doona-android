package dev.doona.android.feature.background

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OemTableTest {
    @Test
    fun makersAreToldByManufacturer() {
        val cases = mapOf(
            "Xiaomi" to Oem.Xiaomi,
            "OPPO" to Oem.Oppo,
            "vivo" to Oem.Vivo,
            "HUAWEI" to Oem.Huawei,
            "HONOR" to Oem.Honor,
            "samsung" to Oem.Samsung,
            "Meizu" to Oem.Meizu,
            "asus" to Oem.Asus,
            "TECNO MOBILE LIMITED" to Oem.Transsion,
            "INFINIX" to Oem.Transsion,
            "itel" to Oem.Transsion,
            "Google" to Oem.Other,
        )
        cases.forEach { (manufacturer, oem) -> assertEquals(manufacturer, oem, detectOem(manufacturer, manufacturer)) }
    }

    @Test
    fun subBrandsAreToldByBrandWhenTheManufacturerIsTheParent() {
        assertEquals(Oem.Xiaomi, detectOem("Xiaomi", "Redmi"))
        assertEquals(Oem.Xiaomi, detectOem("Xiaomi", "POCO"))
        assertEquals(Oem.Xiaomi, detectOem("Redmi", null))
        assertEquals(Oem.Oppo, detectOem("OnePlus", "OnePlus"))
        assertEquals(Oem.Oppo, detectOem("realme", "realme"))
        assertEquals(Oem.Oppo, detectOem("OPPO", "realme"))
        assertEquals(Oem.Vivo, detectOem("vivo", "iQOO"))
        assertEquals(Oem.Vivo, detectOem("iQOO", null))
        assertEquals(Oem.Honor, detectOem("HUAWEI", "HONOR"))
    }

    @Test
    fun anUnknownOrMissingMakerIsOther() {
        assertEquals(Oem.Other, detectOem(null, null))
        assertEquals(Oem.Other, detectOem("", ""))
        assertEquals(Oem.Other, detectOem("Fairphone", "Fairphone"))
        assertEquals(Oem.Other, detectOem("Google", "google"))
    }

    @Test
    fun everyMakerHasStepsAndAButton() {
        Oem.entries.forEach {
            assertEquals("${it.name} steps", 3, it.steps.size)
            assertEquals("${it.name} steps are distinct", it.steps.size, it.steps.toSet().size)
        }
    }

    @Test
    fun everyMakerEndsOnTheAppsOwnSettingsPage() {
        Oem.entries.forEach { assertEquals(it.name, OemLaunch.AppDetails, launchOrder(it).last()) }
        assertEquals(listOf(OemLaunch.AppDetails), launchOrder(Oem.Other))
    }

    @Test
    fun honorTriesItsOwnScreenThenHuaweis() {
        val honor = launchOrder(Oem.Honor)
        assertEquals("com.hihonor.systemmanager", (honor.first() as OemLaunch.Component).pkg)
        assertEquals(launchOrder(Oem.Huawei), honor.drop(1))
    }

    @Test
    fun everyEntryIsWellFormed() {
        Oem.entries.forEach { oem ->
            val order = launchOrder(oem)
            assertEquals("${oem.name} has the app page once", 1, order.count { it == OemLaunch.AppDetails })
            assertEquals("${oem.name} has no repeat", order.size, order.toSet().size)
            order.forEach {
                when (it) {
                    is OemLaunch.Component -> {
                        assertTrue("${oem.name} package ${it.pkg}", PACKAGE.matches(it.pkg))
                        assertTrue("${oem.name} class ${it.cls}", CLASS.matches(it.cls))
                        assertTrue("${oem.name} class ${it.cls} is not an inner class", '$' !in it.cls)
                    }

                    is OemLaunch.Action -> assertTrue("${oem.name} action ${it.action}", PACKAGE.matches(it.action))

                    OemLaunch.AppDetails -> Unit
                }
            }
        }
    }

    @Test
    fun everyMakerWithScreensLeadsWithItsOwn() {
        (Oem.entries - Oem.Other).forEach { assertTrue("${it.name} has a screen before the fallback", launchOrder(it).size > 1) }
    }

    private companion object {
        val PACKAGE = Regex("[a-z][a-z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")
        val CLASS = Regex("[a-z][a-z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")
    }
}
