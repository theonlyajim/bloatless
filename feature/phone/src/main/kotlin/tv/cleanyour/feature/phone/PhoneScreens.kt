package tv.cleanyour.feature.phone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import tv.cleanyour.core.flows.BlockAdsTile
import tv.cleanyour.core.flows.PairFail
import tv.cleanyour.core.flows.PhoneConnectIntent
import tv.cleanyour.core.flows.PhoneConnectState
import tv.cleanyour.core.flows.PhoneManageIntent
import tv.cleanyour.core.flows.PhoneManageState
import tv.cleanyour.core.flows.PhoneResult
import tv.cleanyour.core.flows.Reason
import tv.cleanyour.core.flows.Suspect
import tv.cleanyour.core.model.DeviceKind
import tv.cleanyour.core.model.PackageName
import tv.cleanyour.core.planner.PhoneVerb
import tv.cleanyour.core.probe.InFront
import tv.cleanyour.ui.design.component.CytIcon
import tv.cleanyour.ui.design.component.CytTextField
import tv.cleanyour.ui.design.component.CytTopBar
import tv.cleanyour.ui.design.component.DashStat
import tv.cleanyour.ui.design.component.DashStats
import tv.cleanyour.ui.design.component.Gap
import tv.cleanyour.ui.design.component.IconTile
import tv.cleanyour.ui.design.component.Lead
import tv.cleanyour.ui.design.component.ListDivider
import tv.cleanyour.ui.design.component.ListGroup
import tv.cleanyour.ui.design.component.ListRow
import tv.cleanyour.ui.design.component.Overline
import tv.cleanyour.ui.design.component.PrimaryButton
import tv.cleanyour.ui.design.component.ScreenScaffold
import tv.cleanyour.ui.design.component.ScreenTitle
import tv.cleanyour.ui.design.component.SecondaryButton
import tv.cleanyour.ui.design.component.Spinner
import tv.cleanyour.ui.design.component.SwitchRow
import tv.cleanyour.ui.design.component.TertiaryButton
import tv.cleanyour.ui.design.component.TitleSize
import tv.cleanyour.ui.design.icon.CytIcons
import tv.cleanyour.ui.design.theme.CytTheme
import tv.cleanyour.ui.design.theme.Glow
import java.text.DateFormat
import java.util.Date

// Bloatless 1.1.0 (phones and tablets): the screens of the approved mockup
// (docs/superpowers/specs/assets/2026-11-27-phone-tab-screens.html).

@Composable
internal fun msg(id: Int, vararg args: Pair<String, Any>): String {
    val pattern = stringResource(id)
    if (args.isEmpty()) return pattern
    val locale = LocalConfiguration.current.locales[0]
    return remember(pattern, locale, args.toList()) { android.icu.text.MessageFormat(pattern, locale).format(args.toMap()) }
}

// One row of "Your devices".
data class DeviceRow(val route: String, val name: String, val sub: String, val kind: DeviceKind, val check: Boolean = false)

@Composable
fun StartScreen(devices: List<DeviceRow>, phoneModeOk: Boolean, onRoute: (String) -> Unit, modifier: Modifier = Modifier) {
    ScreenScaffold(Glow.Brand, modifier) {
        ScreenTitle(stringResource(R.string.start_title), Modifier.padding(top = 24.dp))
        Text(stringResource(R.string.start_by), style = CytTheme.type.bodyMedium, color = CytTheme.colors.accent, modifier = Modifier.padding(top = 2.dp))
        Lead(stringResource(R.string.start_lead), Modifier.padding(top = 16.dp, bottom = 12.dp))
        ListGroup {
            ListRow(stringResource(R.string.start_tv), subtitle = stringResource(R.string.start_tv_sub), leading = { IconTile(CytIcons.Tv) }, onClick = { onRoute("setup") })
            ListDivider()
            ListRow(stringResource(R.string.start_this_phone), subtitle = if (phoneModeOk) stringResource(R.string.start_this_phone_sub) else stringResource(R.string.start_needs_android_10),
                leading = { IconTile(CytIcons.Phone) }, onClick = if (phoneModeOk) ({ onRoute("phone/connect/self") }) else null)
            ListDivider()
            ListRow(stringResource(R.string.start_other_phone), subtitle = if (phoneModeOk) stringResource(R.string.start_other_phone_sub) else stringResource(R.string.start_needs_android_10),
                leading = { IconTile(CytIcons.Phone) }, onClick = if (phoneModeOk) ({ onRoute("phone/connect/other") }) else null)
        }
        if (devices.isNotEmpty()) {
            Overline(stringResource(R.string.start_devices), Modifier.padding(start = 4.dp, top = 16.dp, bottom = 8.dp))
            ListGroup {
                devices.forEachIndexed { i, d ->
                    if (i > 0) ListDivider()
                    ListRow(d.name, subtitle = d.sub, leading = { IconTile(if (d.kind == DeviceKind.TV) CytIcons.Tv else CytIcons.Phone) },
                        value = if (d.check) stringResource(R.string.start_device_check) else stringResource(when (d.kind) {
                            DeviceKind.TV -> R.string.start_device_tv; DeviceKind.PHONE -> R.string.start_device_phone; DeviceKind.TABLET -> R.string.start_device_tablet }),
                        onClick = { onRoute(d.route) })
                }
            }
        }
    }
}

@Composable
fun PhoneConnectScreen(state: PhoneConnectState, self: Boolean, onIntent: (PhoneConnectIntent) -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier,
                       onOpenDeveloperOptions: () -> Unit = {}) {
    var code by rememberSaveable { mutableStateOf("") }
    ScreenScaffold(Glow.Tv, modifier, topBar = { CytTopBar(onBack = onBack) }, bottomBar = {
        when (state) {
            is PhoneConnectState.NeedsCode -> PrimaryButton(stringResource(R.string.connect_button), { onIntent(PhoneConnectIntent.Code(code)) }, enabled = code.length == 6)
            PhoneConnectState.Pairing -> PrimaryButton(stringResource(R.string.connect_pairing), {}, loading = true, enabled = false)
            is PhoneConnectState.Failed -> PrimaryButton(stringResource(R.string.connect_retry), { code = ""; onIntent(PhoneConnectIntent.Retry) })
            is PhoneConnectState.Choosing -> if (self) SecondaryButton(stringResource(R.string.connect_open_dev), onOpenDeveloperOptions)
            else -> {}
        }
    }) {
        ScreenTitle(stringResource(if (self) R.string.connect_title_self else R.string.connect_title), size = TitleSize.HEADLINE)
        when (state) {
            is PhoneConnectState.Choosing -> {
                Lead(stringResource(if (state.seen.isNotEmpty()) R.string.connect_choose else if (self) R.string.connect_none_yet_self else R.string.connect_none_yet), Modifier.padding(top = 12.dp, bottom = 12.dp))
                if (state.seen.isEmpty()) Spinner()
                if (state.held != null) Text(stringResource(R.string.connect_held), style = CytTheme.type.bodySmall, color = CytTheme.colors.textSecondary, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
                if (state.slow && state.seen.isEmpty()) Text(stringResource(if (self) R.string.connect_slow_self else R.string.connect_slow), style = CytTheme.type.bodySmall, color = CytTheme.colors.textSecondary, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
                else ListGroup {
                    state.seen.forEachIndexed { i, (pairing, connect) ->
                        if (i > 0) ListDivider()
                        ListRow(pairing.name, subtitle = pairing.host, onClick = { onIntent(PhoneConnectIntent.Pick(pairing, connect)) })
                    }
                }
                Steps(self)
            }
            is PhoneConnectState.NeedsCode, PhoneConnectState.Pairing, is PhoneConnectState.Failed -> {
                val device = (state as? PhoneConnectState.NeedsCode)?.device ?: (state as? PhoneConnectState.Failed)?.pairing?.name ?: ""
                Lead(msg(R.string.connect_lead, "device" to device), Modifier.padding(top = 12.dp, bottom = 12.dp))
                Steps(self)
                CytTextField(code, { v -> code = v.filter { it.isDigit() }.take(6) }, stringResource(R.string.connect_code_label), Modifier.padding(top = 12.dp),
                    keyboardType = KeyboardType.NumberPassword,
                    error = (state as? PhoneConnectState.Failed)?.let { f -> if (f.fail == PairFail.WRONG_CODE) stringResource(R.string.connect_wrong_code) else msg(R.string.connect_failed, "reason" to (f.reason ?: "")) })
                Text(stringResource(R.string.connect_xiaomi), style = CytTheme.type.bodySmall, color = CytTheme.colors.textTertiary, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
            }
            is PhoneConnectState.Done -> Spinner()
        }
    }
}

@Composable
private fun Steps(self: Boolean) {
    ListGroup(Modifier.padding(top = 12.dp)) {
        listOf(R.string.connect_step1, R.string.connect_step2, R.string.connect_step3, if (self) R.string.connect_step4_self else R.string.connect_step4).forEachIndexed { i, s ->
            if (i > 0) ListDivider()
            ListRow(stringResource(s), leading = { IconTile(CytIcons.Circle) }, value = "${i + 1}")
        }
    }
}

enum class PhonePage { MAIN, WHO, SUSPICIOUS }

@Composable
fun PhoneManageScreen(state: PhoneManageState, onIntent: (PhoneManageIntent) -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier, initialPage: PhonePage = PhonePage.MAIN) {
    var page by rememberSaveable { mutableStateOf(initialPage) }
    val back = { if (page != PhonePage.MAIN) page = PhonePage.MAIN else onBack() }
    ScreenScaffold(Glow.Tv, modifier, topBar = { CytTopBar(onBack = back) }, bottomBar = if (page == PhonePage.MAIN && !state.offline) ({
        SecondaryButton(stringResource(R.string.phone_done), { onIntent(PhoneManageIntent.Leave); onBack() }, enabled = !state.busy)
    }) else null) {
        when (page) {
            PhonePage.MAIN -> PhoneMain(state, onIntent, onWho = { page = PhonePage.WHO }, onSuspicious = { page = PhonePage.SUSPICIOUS })
            PhonePage.WHO -> WhoPage(state, onIntent)
            PhonePage.SUSPICIOUS -> SuspiciousPage(state, onIntent)
        }
    }
    state.confirmRemove?.let { pkg ->
        AlertDialog(onDismissRequest = { onIntent(PhoneManageIntent.CancelRemove) },
            title = { Text(msg(R.string.remove_title, "app" to pkg.value)) }, text = { Text(stringResource(R.string.remove_body)) },
            confirmButton = { TertiaryButton(stringResource(R.string.remove_yes), { onIntent(PhoneManageIntent.ConfirmRemove(pkg)) }) },
            dismissButton = { TertiaryButton(stringResource(R.string.remove_no), { onIntent(PhoneManageIntent.CancelRemove) }) })
    }
}

// What the last tap did when it did not work (review 4): a refusal with its reason, or a failure.
// 1.1.2 (field test): shown on the page where the button was tapped, not only on the main page.
@Composable
private fun ResultNote(state: PhoneManageState) {
    if (state.securitySettingsNeeded) Text(stringResource(R.string.phone_security_note), style = CytTheme.type.bodySmall, color = CytTheme.colors.warning, modifier = Modifier.padding(top = 12.dp))
    when (state.lastResult) {
        PhoneResult.BLOCK_ADS_NO_DNS -> stringResource(R.string.phone_no_dns)
        PhoneResult.REFUSED -> msg(R.string.phone_refused, "reason" to (state.lastReason ?: ""))
        PhoneResult.FAILED -> stringResource(R.string.phone_failed)
        else -> null
    }?.let { Text(it, style = CytTheme.type.bodySmall, color = CytTheme.colors.warning, modifier = Modifier.padding(top = 12.dp)) }
}

@Composable
private fun PhoneMain(state: PhoneManageState, onIntent: (PhoneManageIntent) -> Unit, onWho: () -> Unit, onSuspicious: () -> Unit) {
    val phone = state.phone
    ScreenTitle(phone?.nickname ?: "", size = TitleSize.HEADLINE)
    if (phone != null) Text("${phone.facts.model} · Android ${phone.facts.release}", style = CytTheme.type.bodySmall, color = CytTheme.colors.textTertiary, modifier = Modifier.padding(top = 2.dp, bottom = 12.dp))
    if (state.offline) { Lead(stringResource(R.string.phone_offline)); return }
    if (state.loading) { Spinner(); return }
    DashStats(listOf(
        DashStat("${state.suspicious.count { !it.usedByPhone }}", stringResource(R.string.phone_stat_suspicious)),
        DashStat("${state.switchedOff}", stringResource(R.string.phone_stat_off)),
        DashStat(state.restorePointAtMs?.let { DateFormat.getDateInstance(DateFormat.SHORT).format(Date(it)) } ?: "–", stringResource(R.string.phone_stat_restore)),
    ))
    ResultNote(state)
    ListGroup(Modifier.padding(top = 12.dp)) {
        ListRow(stringResource(R.string.phone_who), subtitle = stringResource(R.string.phone_who_sub), leading = { IconTile(CytIcons.Search) }, onClick = { onIntent(PhoneManageIntent.RefreshWho); onWho() })
        ListDivider()
        ListRow(stringResource(R.string.phone_suspicious), subtitle = msg(R.string.phone_suspicious_sub, "count" to state.suspicious.count { !it.usedByPhone }),
            leading = { IconTile(CytIcons.Warning) }, onClick = onSuspicious)
    }
    ListGroup(Modifier.padding(top = 12.dp)) {
        SwitchRow(stringResource(R.string.phone_block_ads), state.blockAds == BlockAdsTile.ON, { onIntent(PhoneManageIntent.SetBlockAds(it)) },
            subtitle = stringResource(R.string.phone_block_ads_sub), enabled = !state.busy && state.blockAds != BlockAdsTile.NEEDS_ANDROID_9)
        ListDivider()
        SwitchRow(stringResource(R.string.phone_sideload), state.sideloadBlocked, { onIntent(PhoneManageIntent.SetSideload(it)) },
            subtitle = stringResource(R.string.phone_sideload_sub), enabled = !state.busy)
    }
    ListGroup(Modifier.padding(top = 12.dp)) {
        ListRow(stringResource(R.string.phone_restore), subtitle = stringResource(R.string.phone_restore_sub), leading = { IconTile(CytIcons.Undo) }, onClick = { onIntent(PhoneManageIntent.UndoEverything) })
    }
}

@Composable
private fun WhoPage(state: PhoneManageState, onIntent: (PhoneManageIntent) -> Unit) {
    ScreenTitle(stringResource(R.string.phone_who), size = TitleSize.HEADLINE)
    val who = state.who
    if (who == null) { Lead(stringResource(R.string.who_nothing), Modifier.padding(top = 12.dp)); return }
    val app = state.apps.firstOrNull { it.pkg == who.pkg }
    val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(who.atMs))
    ListGroup(Modifier.padding(top = 12.dp)) {
        ListRow(who.pkg.value, subtitle = listOfNotNull(
            if (who.overlay) stringResource(R.string.who_overlay) else who.over?.let { msg(R.string.who_over, "time" to time, "app" to it.value) } ?: msg(R.string.who_was_in_front, "time" to time),
            app?.firstInstallMs?.let { msg(R.string.who_installed, "date" to DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it))) },
        ).joinToString("\n"), leading = { IconTile(CytIcons.Warning) })
    }
    Actions(who.pkg, app?.preload == true, app?.drawsOver == true, app?.notificationsMuted == true, onIntent, state.busy)
    ResultNote(state)
    val rest = state.inFront.filter { it != who && !it.overlay }.take(5)
    if (rest.isNotEmpty()) {
        Overline(stringResource(R.string.who_recent), Modifier.padding(start = 4.dp, top = 16.dp, bottom = 8.dp))
        ListGroup { rest.forEachIndexed { i, f -> if (i > 0) ListDivider(); ListRow(f.pkg.value, subtitle = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(f.atMs))) } }
    }
}

@Composable
private fun Actions(pkg: PackageName, preload: Boolean, drawsOver: Boolean, muted: Boolean, onIntent: (PhoneManageIntent) -> Unit, busy: Boolean) {
    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!preload) PrimaryButton(stringResource(R.string.who_remove), { onIntent(PhoneManageIntent.Act(PhoneVerb.REMOVE, pkg)) }, enabled = !busy)
        else PrimaryButton(stringResource(R.string.who_switch_off), { onIntent(PhoneManageIntent.Act(PhoneVerb.SWITCH_OFF, pkg)) }, enabled = !busy)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (drawsOver) SecondaryButton(stringResource(R.string.who_stop), { onIntent(PhoneManageIntent.Act(PhoneVerb.STOP_DRAWING, pkg)) }, Modifier.weight(1f), enabled = !busy)
            if (muted) SecondaryButton(stringResource(R.string.who_unmute), { onIntent(PhoneManageIntent.Act(PhoneVerb.UNMUTE, pkg)) }, Modifier.weight(1f), enabled = !busy)
            else SecondaryButton(stringResource(R.string.who_mute), { onIntent(PhoneManageIntent.Act(PhoneVerb.MUTE, pkg)) }, Modifier.weight(1f), enabled = !busy)
        }
    }
}

@Composable
private fun SuspiciousPage(state: PhoneManageState, onIntent: (PhoneManageIntent) -> Unit) {
    ScreenTitle(stringResource(R.string.phone_suspicious), size = TitleSize.HEADLINE)
    if (state.suspicious.isEmpty()) { Lead(msg(R.string.phone_suspicious_sub, "count" to 0), Modifier.padding(top = 12.dp)); return }
    for (s in state.suspicious) {
        ListGroup(Modifier.padding(top = 12.dp)) {
            ListRow(s.app.pkg.value, subtitle = reasons(s), leading = { IconTile(if (s.usedByPhone) CytIcons.Shield else CytIcons.Warning) })
        }
        if (!s.usedByPhone) Actions(s.app.pkg, s.app.preload, s.app.drawsOver, s.app.notificationsMuted, onIntent, state.busy)
    }
    ResultNote(state)
}

@Composable
private fun reasons(s: Suspect): String = buildList {
    if (s.usedByPhone) add(stringResource(R.string.used_by_phone))
    if (s.app.preload) add(stringResource(R.string.came_with_phone))
    for (r in s.reasons.sortedBy { it.ordinal }) add(stringResource(when (r) {
        Reason.DRAWS_OVER -> R.string.reason_draws_over; Reason.HIDDEN_ICON -> R.string.reason_hidden_icon
        Reason.NEW -> R.string.reason_new; Reason.OUTSIDE_PLAY -> R.string.reason_outside_play }))
}.joinToString(" · ")
