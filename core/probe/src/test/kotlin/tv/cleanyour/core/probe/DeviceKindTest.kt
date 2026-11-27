package tv.cleanyour.core.probe

import tv.cleanyour.core.model.DeviceKind
import kotlin.test.Test
import kotlin.test.assertEquals

// Bloatless 1.1.0: what a connected device is, from ro.build.characteristics and the leanback feature.
class DeviceKindTest {
    @Test fun kindFromCharacteristics() {
        assertEquals(DeviceKind.TV, DeviceKinds.of("tv", leanback = false))
        assertEquals(DeviceKind.TV, DeviceKinds.of("default", leanback = true))
        assertEquals(DeviceKind.TABLET, DeviceKinds.of("tablet,nosdcard", leanback = false))
        assertEquals(DeviceKind.PHONE, DeviceKinds.of("default", leanback = false))
        assertEquals(DeviceKind.PHONE, DeviceKinds.of("", leanback = false))
    }
}
