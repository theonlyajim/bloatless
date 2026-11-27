package tv.cleanyour.core.spec

import tv.cleanyour.core.model.PackageName
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

// Bloatless 1.2.0 (brand extras): the bundled UAD-ng list (tools/bloatless-extras/make.py).
class PhoneExtrasTest {
    private val header = "# uad-ng abc1234 schema 1\n"

    @Test fun parsesARow() {
        val c = BundledPhoneExtras.parse(header + "com.x.y\tR\tADS\tX\tcom.a.b,com.c.d\tdoes x\n")
        assertEquals("abc1234", c.uadCommit)
        val e = c.entries.getValue(PackageName("com.x.y"))
        assertEquals(ExtraTier.RECOMMENDED, e.tier)
        assertEquals(ExtraGroup.ADS, e.group)
        assertEquals("X", e.name)
        assertEquals(listOf(PackageName("com.a.b"), PackageName("com.c.d")), e.neededBy)
        assertEquals("does x", e.description)
        assertEquals(emptyList(), BundledPhoneExtras.parse(header + "com.x.y\tA\tBRAND\tX\t\td\n").entries.getValue(PackageName("com.x.y")).neededBy)
    }

    @Test fun rejectsBadRows() {
        assertFailsWith<IllegalArgumentException> { BundledPhoneExtras.parse("com.x.y\tR\tADS\tX\t\td\n") }
        assertFailsWith<IllegalArgumentException> { BundledPhoneExtras.parse(header + "com.x.y\tR\tADS\tX\td\n") }
        assertFailsWith<IllegalArgumentException> { BundledPhoneExtras.parse(header + "com.x.y\tE\tADS\tX\t\td\n") }
        assertFailsWith<IllegalArgumentException> { BundledPhoneExtras.parse(header + "com.x.y\tR\tADS\tX\t\td\ncom.x.y\tR\tADS\tX\t\td\n") }
    }

    @Test fun bundledIsPinned() {
        val c = BundledPhoneExtras.bundled
        assertEquals("61fda8b", c.uadCommit)
        assertTrue(c.entries.size in 4000..4400, "size ${c.entries.size}")
        assertEquals(ExtraGroup.ADS, c.entries.getValue(PackageName("com.miui.msa.global")).group)
        assertEquals("GetApps", c.entries.getValue(PackageName("com.xiaomi.mipicks")).name)
        assertTrue(PackageName("com.google.android.gms") !in c.entries, "Expert entries are not bundled")
        // Final review 5: the only camera on Android Go phones, and VoLTE calls: never ticked by default.
        assertEquals(ExtraTier.ADVANCED, c.entries.getValue(PackageName("com.google.android.apps.cameralite")).tier)
        assertEquals(ExtraTier.ADVANCED, c.entries.getValue(PackageName("com.qualcomm.qti.ims")).tier)
    }
}
