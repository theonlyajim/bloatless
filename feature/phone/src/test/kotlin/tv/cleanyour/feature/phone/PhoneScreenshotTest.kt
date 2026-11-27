package tv.cleanyour.feature.phone

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tv.cleanyour.core.discovery.ServiceRef
import tv.cleanyour.core.flows.BlockAdsTile
import tv.cleanyour.core.flows.PairFail
import tv.cleanyour.core.flows.PhoneConnectState
import tv.cleanyour.core.flows.PhoneManageState
import tv.cleanyour.core.flows.Reason
import tv.cleanyour.core.flows.Suspect
import tv.cleanyour.core.model.DeviceKind
import tv.cleanyour.core.model.PackageName
import tv.cleanyour.core.probe.InFront
import tv.cleanyour.core.probe.PhoneApp
import tv.cleanyour.testing.fixtures.Samples
import java.util.TimeZone

private const val NOW = 1_795_745_000_000L
private fun app(p: String, draws: Boolean = false, preload: Boolean = false, installer: String? = "com.android.vending", first: Long = NOW - 3 * 86_400_000L, visible: Boolean = true) =
    PhoneApp(PackageName(p), null, installer, first, visible, draws, false, preload, true, false)
private val game = app("com.puzzle.jewel.block", draws = true, visible = false)
private val cleaner = app("com.super.cleaner.pro", draws = true, installer = "com.android.chrome", first = NOW - 40 * 86_400_000L)
private val fb = app("com.facebook.katana", preload = true, installer = null, first = NOW - 400 * 86_400_000L, visible = true)
private val mak = Samples.tv().copy(nickname = "Phone Mak", kind = DeviceKind.PHONE, facts = Samples.miTvFacts().copy(model = "Redmi Note 12", release = "14", brand = "Redmi"))
private val manage = PhoneManageState(phone = mak, loading = false, apps = listOf(game, cleaner, fb),
    suspicious = listOf(Suspect(game, setOf(Reason.DRAWS_OVER, Reason.HIDDEN_ICON, Reason.NEW), false), Suspect(cleaner, setOf(Reason.DRAWS_OVER, Reason.OUTSIDE_PLAY), false)),
    inFront = listOf(InFront(game.pkg, NOW, PackageName("com.whatsapp"), overlay = true), InFront(PackageName("com.whatsapp"), NOW - 120_000, null, false), InFront(cleaner.pkg, NOW - 660_000, null, false)),
    who = InFront(game.pkg, NOW, PackageName("com.whatsapp"), overlay = true), blockAds = BlockAdsTile.ON, sideloadBlocked = true, restorePointAtMs = NOW, switchedOff = 12)
private val pairing = ServiceRef("adb-R5CX20-abc", "192.168.1.23", 37001)

object PhoneShots {
    val all: List<Shot> = listOf(
        Shot("start", 900.dp) { StartScreen(listOf(
            DeviceRow("manage/x", "Mi TV 4A", "Living room · MiTV-AXSO0", DeviceKind.TV),
            DeviceRow("phone/y", "Phone Mak", "Redmi Note 12", DeviceKind.PHONE, check = true),
            DeviceRow("phone/z", "This phone", "Galaxy A55", DeviceKind.PHONE)), phoneModeOk = true, onRoute = {}) },
        Shot("start_android9") { StartScreen(emptyList(), phoneModeOk = false, onRoute = {}) },
        Shot("connect_choose") { PhoneConnectScreen(PhoneConnectState.Choosing(listOf(pairing to null)), self = false, onIntent = {}, onBack = {}) },
        Shot("connect_code", 1000.dp) { PhoneConnectScreen(PhoneConnectState.NeedsCode("Phone Mak", pairing, null, false), self = false, onIntent = {}, onBack = {}) },
        Shot("connect_wrong_code", 1000.dp) { PhoneConnectScreen(PhoneConnectState.Failed(PairFail.WRONG_CODE, null, pairing, null), self = false, onIntent = {}, onBack = {}) },
        Shot("connect_self", 1000.dp) { PhoneConnectScreen(PhoneConnectState.NeedsCode("This phone", pairing, null, true), self = true, onIntent = {}, onBack = {}) },
        Shot("phone_manage", 1000.dp) { PhoneManageScreen(manage, {}, {}) },
        Shot("phone_manage_xiaomi_note", 1000.dp) { PhoneManageScreen(manage.copy(securitySettingsNeeded = true), {}, {}) },
        Shot("phone_manage_refused", 1000.dp) { PhoneManageScreen(manage.copy(lastResult = tv.cleanyour.core.flows.PhoneResult.REFUSED, lastReason = "com.swiftkey.keyboard: used by the phone"), {}, {}) },
        Shot("phone_who", 1000.dp) { PhoneManageScreen(manage, {}, {}, initialPage = PhonePage.WHO) },
        Shot("phone_suspicious", 1200.dp) { PhoneManageScreen(manage, {}, {}, initialPage = PhonePage.SUSPICIOUS) },
        Shot("phone_remove_confirm") { PhoneManageScreen(manage.copy(confirmRemove = game.pkg), {}, {}, initialPage = PhonePage.WHO) },
    )
}

@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h2400dp-xhdpi")
class PhoneScreenshotTest(private val shot: Shot, private val variant: Variant) {
    @get:Rule val compose = createComposeRule()
    @Before fun fixedTimeZone() { TimeZone.setDefault(TimeZone.getTimeZone("UTC")) }
    @Test fun shot() = compose.shoot(shot, variant)
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} {1}")
        fun params(): List<Array<Any>> = PhoneShots.all.flatMap { s -> Variant.entries.map { v -> arrayOf<Any>(s, v) } }
    }
}
