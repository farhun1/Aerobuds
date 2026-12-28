package app.aerobuds.ui

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import app.aerobuds.HeadsetViewModel
import app.aerobuds.Link
import app.aerobuds.audio.PhoneEq
import app.aerobuds.bt.AudioDevice
import app.aerobuds.bt.Devices
import app.aerobuds.find.PhoneFinder
import app.aerobuds.headset.Route
import app.aerobuds.realme.CustomEq
import app.aerobuds.realme.Feature
import app.aerobuds.realme.FitTest
import app.aerobuds.realme.RealmeProfile
import app.aerobuds.shared.SharedBrands
import app.aerobuds.ui.components.*
import app.aerobuds.ui.theme.Aero

private enum class Screen { HOME, EQ, FIT, HOSTS }

@Composable
fun AppRoot(vm: HeadsetViewModel) {
    val context = LocalContext.current
    val needsPermission = Build.VERSION.SDK_INT >= 31
    fun allowed() = !needsPermission ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(allowed()) }
    var refused by remember { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; refused = !it }

    // Some earphones are found only by a scan. That needs a permission of its own, asked for when one of them is opened.
    // If it is refused, connecting says what is missing.
    val requestScan = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.asking?.let(vm::select); vm.asking = null }
    fun open(device: AudioDevice) {
        val scans = Build.VERSION.SDK_INT >= 31 && device.support.routes.any { it is Route.Shared && SharedBrands.needsScan(it.device) } &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED
        if (scans) { vm.asking = device; requestScan.launch(Manifest.permission.BLUETOOTH_SCAN) } else vm.select(device)
    }

    // The control link is only held while the app is on screen.
    // It lives here, above the pages, so moving between them never drops or reopens it.
    LifecycleStartEffect(granted) {
        // The permission can change in the system settings while the app is off screen.
        granted = allowed()
        if (granted) {
            PhoneEq.resume(context)
            PhoneFinder.resume(context)
            vm.reload()
            if (vm.selected != null) vm.connect()
        }
        // Keeps the list right when Bluetooth or a headset is switched on from the quick settings panel.
        val changes = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { if (allowed()) vm.onBluetoothChanged() }
        }
        // Exported because the Bluetooth process, not the system one, sends some of these.
        ContextCompat.registerReceiver(
            context, changes, IntentFilter().apply { Devices.CHANGES.forEach(::addAction) }, ContextCompat.RECEIVER_EXPORTED,
        )
        onStopOrDispose {
            context.unregisterReceiver(changes)
            vm.disconnect()
        }
    }

    var route by rememberSaveable { mutableStateOf(Screen.HOME) }
    var about by rememberSaveable { mutableStateOf(false) }
    val pages = rememberSaveableStateHolder()

    RingingDialog()
    Surface(Modifier.fillMaxSize(), color = Aero.Background, contentColor = Aero.Text) {
        Box(
            Modifier.fillMaxSize().safeDrawingPadding(),
            Alignment.TopCenter,
        ) {
            val device = vm.selected
            val profile = vm.profile
            val act: Act = { vm.run(it) }
            when {
                !granted -> ScreenColumn { PermissionScreen(refused) { request.launch(Manifest.permission.BLUETOOTH_CONNECT) } }
                device == null -> ScreenColumn {
                    DeviceList(vm.bluetooth, vm.devices, { vm.reload() }) {
                        route = Screen.HOME
                        pages.removeState(Screen.HOME.name)
                        open(it)
                    }
                    LinkButton("About & privacy", { about = true })
                }
                else -> {
                    val page = if (profile == null || (route == Screen.EQ && vm.draft == null)) Screen.HOME else route
                    val status: @Composable () -> Unit = {
                        LinkStatus(vm.link, vm.busy, vm.message, { vm.refresh() }, { vm.connect() })
                        if (page != Screen.HOME && vm.finding) PrimaryButton("Stop sound", { vm.setFind(false) })
                    }
                    val home = { route = Screen.HOME }
                    pages.SaveableStateProvider(page.name) {
                        when (page) {
                            Screen.HOME -> {
                                BackHandler { vm.select(null) }
                                ScreenColumn {
                                    BackButton("Back to devices", { vm.select(null) })
                                    ScreenTitle(displayName(device.name))
                                    if (profile != null) {
                                        status()
                                        HeadsetScreen(
                                            vm, profile, act,
                                            onEditEq = { eq ->
                                                vm.draft = EqDraft.of(eq ?: CustomEq.flat(profile, ""))
                                                route = Screen.EQ
                                            },
                                            onFitTest = { route = Screen.FIT },
                                            onHosts = { route = Screen.HOSTS },
                                        )
                                        val hosts = (vm.state.hosts as? Feature.Value)?.value.orEmpty()
                                        Diagnostics(vm.log, hosts.map { it.address } + device.address)
                                    } else if (vm.route != null) {
                                        status()
                                        BrandScreen(vm, device)
                                        Diagnostics(vm.log, listOf(device.address))
                                    } else GenericScreen(device)
                                    LinkButton("About & privacy", { about = true })
                                }
                            }
                            Screen.EQ -> vm.draft?.let {
                                EqEditorScreen(
                                    it, { new -> vm.draft = new },
                                    saving = vm.savingDraft,
                                    canSend = vm.link == Link.CONNECTED && !vm.busy,
                                    onSave = { vm.saveDraft() },
                                    onClose = { vm.draft = null; route = Screen.HOME },
                                    status = status,
                                )
                            }
                            Screen.FIT -> profile?.let { FitPage(vm, it, home, status) }
                            Screen.HOSTS -> {
                                BackHandler { home() }
                                ScreenColumn {
                                    BackButton("Back", home)
                                    ScreenTitle("Remembered devices")
                                    status()
                                    HostsScreen(vm.state.hosts, vm.link == Link.CONNECTED && !vm.busy, act) { vm.refresh() }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (about) AboutSheet { about = false }
    }
}

@Composable
private fun FitPage(vm: HeadsetViewModel, profile: RealmeProfile, onClose: () -> Unit, status: @Composable () -> Unit) {
    var started by remember { mutableStateOf(false) }
    // Runs both when the page is left and when the app goes off screen.
    LifecycleStartEffect(profile.name) {
        onStopOrDispose {
            // "busy" covers a start that has been sent but not yet reported as running.
            if (vm.state.fitTest == FitTest.Running || (started && vm.busy)) vm.run { fitTest(false) }
            started = false
        }
    }
    BackHandler { onClose() }
    ScreenColumn {
        BackButton("Back", onClose)
        ScreenTitle("Ear-fit test")
        status()
        FitTestScreen(
            vm.state.fitTest,
            enabled = vm.link == Link.CONNECTED && !vm.busy,
            onStart = { started = true; vm.run { fitTest(true) } },
            onCancel = { started = false; vm.run { fitTest(false) } },
            onRetry = { started = true; vm.run { fitTest(false) ?: fitTest(true) } },
        )
    }
}
