/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.display

import android.app.Presentation
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color as AndroidColor
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets as PlatformWindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

private const val TAG = "DuoShellDualScreen"

@Immutable
data class SecondaryDisplayState(
    val primaryDisplayId: Int = Display.DEFAULT_DISPLAY,
    val display: Display? = null,
    val descriptor: DisplayDescriptor? = null,
    val requiresHostRelocationToDefault: Boolean = false
) {
    internal fun differsFrom(other: SecondaryDisplayState): Boolean {
        val displayIdChanged = primaryDisplayId != other.primaryDisplayId ||
            display?.displayId != other.display?.displayId
        return displayIdChanged ||
            descriptor != other.descriptor ||
            requiresHostRelocationToDefault != other.requiresHostRelocationToDefault
    }
}

internal data class PresentationInsetEdgesPx(
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0
)

internal object PresentationSafeInsets {
    fun resolveContainerPaddingPx(
        visibleSystemBars: PresentationInsetEdgesPx,
        navBarVisibleOrUnknown: Boolean,
        displayBoundsHeightPx: Int,
        appBoundsBottomPx: Int
    ): PresentationInsetEdgesPx {
        val appBoundsBottomInset = if (
            navBarVisibleOrUnknown &&
            displayBoundsHeightPx > 0 &&
            appBoundsBottomPx in 1 until displayBoundsHeightPx
        ) {
            displayBoundsHeightPx - appBoundsBottomPx
        } else {
            0
        }
        return PresentationInsetEdgesPx(
            left = visibleSystemBars.left.coerceAtLeast(0),
            top = visibleSystemBars.top.coerceAtLeast(0),
            right = visibleSystemBars.right.coerceAtLeast(0),
            bottom = maxOf(visibleSystemBars.bottom.coerceAtLeast(0), appBoundsBottomInset)
        )
    }

    fun readDisplayAppBoundsFallback(context: Context): Pair<Int, Int> {
        val resources = context.resources
        val appHeight = resources.displayMetrics.heightPixels
        val boundsHeight = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val wm = context.getSystemService(WindowManager::class.java)
            wm?.currentWindowMetrics?.bounds?.height() ?: appHeight
        } else {
            appHeight
        }
        return boundsHeight to appHeight
    }

    fun readPlatformVisibleBars(context: Context): Pair<PresentationInsetEdgesPx, Boolean> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            readPlatformVisibleBarsApi30(context)
        } else {
            PresentationInsetEdgesPx() to true
        }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun readPlatformVisibleBarsApi30(context: Context): Pair<PresentationInsetEdgesPx, Boolean> {
        val windowInsets = context.getSystemService(WindowManager::class.java)?.currentWindowMetrics?.windowInsets
        return if (windowInsets == null) {
            PresentationInsetEdgesPx() to true
        } else {
            val mask = PlatformWindowInsets.Type.systemBars() or PlatformWindowInsets.Type.displayCutout()
            val sys = windowInsets.getInsets(mask)
            val navVisible = windowInsets.isVisible(PlatformWindowInsets.Type.navigationBars())
            PresentationInsetEdgesPx(
                left = sys.left,
                top = sys.top,
                right = sys.right,
                bottom = sys.bottom
            ) to navVisible
        }
    }
}

private data class PresentationOwners(
    val lifecycleOwner: LifecycleOwner?,
    val viewModelStoreOwner: ViewModelStoreOwner?,
    val savedStateRegistryOwner: SavedStateRegistryOwner?
)

/**
 * Observes attached Android displays via [DisplayManager] and returns the active secondary display
 * candidate alongside the host activity's primary display ID.
 */
@Composable
fun rememberSecondaryDisplayState(): State<SecondaryDisplayState> {
    val context = LocalContext.current
    val displayManager = remember(context) {
        context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
    }
    val state: MutableState<SecondaryDisplayState> = remember(context, displayManager) {
        mutableStateOf(resolveSecondaryDisplayState(context, displayManager))
    }

    DisposableEffect(context, displayManager) {
        val manager = displayManager
        if (manager == null) {
            onDispose {}
        } else {
            val refresh = {
                val next = resolveSecondaryDisplayState(context, manager)
                if (state.value.differsFrom(next)) {
                    state.value = next
                }
            }
            refresh()
            val listener = object : DisplayManager.DisplayListener {
                override fun onDisplayAdded(displayId: Int) = refresh()
                override fun onDisplayRemoved(displayId: Int) = refresh()
                override fun onDisplayChanged(displayId: Int) {
                    val current = state.value
                    val activeSecondaryId = current.descriptor?.displayId
                    if (activeSecondaryId != null && displayId == current.primaryDisplayId) return
                    if (activeSecondaryId != null && displayId != activeSecondaryId) return
                    refresh()
                }
            }
            manager.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
            onDispose {
                manager.unregisterDisplayListener(listener)
            }
        }
    }

    return state
}

/**
 * Hosts Compose content inside a single Android [Presentation] window on [targetDisplay] while active
 * and foreground-started. Updates recompose inside the existing window without dismiss/recreate cycles
 * so secondary E-Ink displays never flash on state changes.
 */
@Composable
fun DualScreenPresentationEffect(
    enabled: Boolean,
    targetDisplay: Display?,
    contentRotationDegrees: Float = 0f,
    backgroundColorArgb: Int = AndroidColor.BLACK,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val latestContent by rememberUpdatedState(content)
    val latestRotationDegrees by rememberUpdatedState(contentRotationDegrees)
    val latestBackgroundColorArgb by rememberUpdatedState(backgroundColorArgb)
    val hostOwners = remember(context, hostView) { resolvePresentationOwners(context, hostView) }
    val displayKey = if (enabled) targetDisplay?.displayId else null
    val lifecycleOwner = hostOwners.lifecycleOwner
    val activePresentation = remember { arrayOfNulls<DuoShellSecondaryPresentation>(1) }
    val isActivityStartedState = remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == true)
    }

    DisposableEffect(lifecycleOwner) {
        val owner = lifecycleOwner
        if (owner == null) {
            onDispose {}
        } else {
            isActivityStartedState.value = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> isActivityStartedState.value = true
                    Lifecycle.Event.ON_STOP -> isActivityStartedState.value = false
                    else -> Unit
                }
            }
            owner.lifecycle.addObserver(observer)
            onDispose {
                owner.lifecycle.removeObserver(observer)
            }
        }
    }

    val isActivityStarted = isActivityStartedState.value
    DisposableEffect(enabled, isActivityStarted, displayKey, targetDisplay, lifecycleOwner) {
        if (!enabled || !isActivityStarted || targetDisplay == null || lifecycleOwner == null) {
            activePresentation[0] = null
            onDispose {}
        } else {
            val outerContext = context.findActivity() ?: context
            val presentation = DuoShellSecondaryPresentation(
                outerContext = outerContext,
                display = targetDisplay,
                owners = hostOwners,
                initialRotationDegrees = latestRotationDegrees,
                initialBackgroundColorArgb = latestBackgroundColorArgb,
                content = { latestContent() }
            )
            activePresentation[0] = presentation
            showPresentationSafely(presentation)
            onDispose {
                if (activePresentation[0] === presentation) {
                    activePresentation[0] = null
                }
                dismissPresentationSafely(presentation)
            }
        }
    }

    SideEffect {
        activePresentation[0]?.updatePresentationAppearance(
            rotationDegrees = contentRotationDegrees,
            backgroundColorArgb = backgroundColorArgb
        )
    }
}

private class DuoShellSecondaryPresentation(
    outerContext: Context,
    display: Display,
    private val owners: PresentationOwners,
    initialRotationDegrees: Float = 0f,
    initialBackgroundColorArgb: Int = AndroidColor.BLACK,
    private val content: @Composable () -> Unit
) : Presentation(outerContext, display) {

    private var insetContainer: FrameLayout? = null
    private var composeView: ComposeView? = null
    private var pendingRotationDegrees: Float = initialRotationDegrees
    private var pendingBackgroundColorArgb: Int = initialBackgroundColorArgb

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window?.decorView?.let { decorView ->
            attachPresentationOwners(decorView, owners)
        }
        val view = ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            attachPresentationOwners(this, owners)
            rotation = pendingRotationDegrees
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setContent {
                content()
            }
        }
        val container = FrameLayout(context).apply {
            setBackgroundColor(pendingBackgroundColorArgb)
            attachPresentationOwners(this, owners)
            addView(view)
        }
        composeView = view
        insetContainer = container
        setContentView(container)
        configurePresentationWindow()
        installSafeInsetPadding(container)
    }

    fun updatePresentationAppearance(rotationDegrees: Float, backgroundColorArgb: Int) {
        pendingRotationDegrees = rotationDegrees
        pendingBackgroundColorArgb = backgroundColorArgb
        insetContainer?.setBackgroundColor(backgroundColorArgb)
        composeView?.let { view ->
            if (view.rotation != rotationDegrees) {
                view.rotation = rotationDegrees
                view.invalidate()
            }
        }
    }

    private fun installSafeInsetPadding(container: FrameLayout) {
        val (boundsH, appH) = PresentationSafeInsets.readDisplayAppBoundsFallback(context)
        val (initialBars, initialNavVisible) = PresentationSafeInsets.readPlatformVisibleBars(context)
        applyPaddingIfChanged(
            container,
            PresentationSafeInsets.resolveContainerPaddingPx(
                visibleSystemBars = initialBars,
                navBarVisibleOrUnknown = initialNavVisible,
                displayBoundsHeightPx = boundsH,
                appBoundsBottomPx = appH
            )
        )
        ViewCompat.setOnApplyWindowInsetsListener(container) { target, windowInsets ->
            val mask = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            val sys = windowInsets.getInsets(mask)
            val navVisible = windowInsets.isVisible(WindowInsetsCompat.Type.navigationBars())
            val (liveBoundsH, liveAppH) = PresentationSafeInsets.readDisplayAppBoundsFallback(context)
            val pad = PresentationSafeInsets.resolveContainerPaddingPx(
                visibleSystemBars = PresentationInsetEdgesPx(
                    left = sys.left,
                    top = sys.top,
                    right = sys.right,
                    bottom = sys.bottom
                ),
                navBarVisibleOrUnknown = navVisible,
                displayBoundsHeightPx = liveBoundsH,
                appBoundsBottomPx = liveAppH
            )
            applyPaddingIfChanged(target, pad)
            windowInsets.inset(pad.left, pad.top, pad.right, pad.bottom)
        }
        ViewCompat.requestApplyInsets(container)
    }

    private fun applyPaddingIfChanged(view: View, pad: PresentationInsetEdgesPx) {
        val current = PresentationInsetEdgesPx(
            left = view.paddingLeft,
            top = view.paddingTop,
            right = view.paddingRight,
            bottom = view.paddingBottom
        )
        if (current != pad) {
            view.setPadding(pad.left, pad.top, pad.right, pad.bottom)
        }
    }

    private fun configurePresentationWindow() {
        val presentationWindow = window ?: return
        presentationWindow.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        presentationWindow.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        )
        WindowCompat.setDecorFitsSystemWindows(presentationWindow, false)
        val controller = WindowInsetsControllerCompat(presentationWindow, presentationWindow.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
    }
}

private fun resolveSecondaryDisplayState(context: Context, displayManager: DisplayManager?): SecondaryDisplayState {
    val primaryDisplayId = resolvePrimaryDisplayId(context)
    if (displayManager == null) {
        return SecondaryDisplayState(primaryDisplayId = primaryDisplayId)
    }
    val presentationIds = displayManager
        .getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
        .map { it.displayId }
        .toSet()
    val validDisplays = displayManager.displays.filter { it.isValid }
    val descriptors = validDisplays.map { display ->
        val isPresentation =
            (display.flags and Display.FLAG_PRESENTATION) != 0 ||
                display.displayId in presentationIds
        toDisplayDescriptor(context, display, isPresentation)
    }
    val topology = resolveDualScreenTopology(
        displays = descriptors,
        primaryDisplayId = primaryDisplayId,
        defaultDisplayId = Display.DEFAULT_DISPLAY
    )
    val chosenDisplay = if (topology.requiresHostRelocationToDefault) {
        null
    } else {
        topology.secondaryDescriptor?.let { target ->
            validDisplays.firstOrNull { it.displayId == target.displayId }
        }
    }
    return SecondaryDisplayState(
        primaryDisplayId = primaryDisplayId,
        display = chosenDisplay,
        descriptor = topology.secondaryDescriptor,
        requiresHostRelocationToDefault = topology.requiresHostRelocationToDefault
    )
}

private fun resolvePrimaryDisplayId(context: Context): Int {
    val activity = context.findActivity()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        activity?.display?.displayId?.let { return it }
    }
    @Suppress("DEPRECATION")
    val legacyDisplayId = activity?.windowManager?.defaultDisplay?.displayId
    if (legacyDisplayId != null) return legacyDisplayId
    val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
    return displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.displayId ?: Display.DEFAULT_DISPLAY
}

private fun toDisplayDescriptor(context: Context, display: Display, isPresentationCapable: Boolean): DisplayDescriptor {
    val metrics = context.createDisplayContext(display).resources.displayMetrics
    val mode = runCatching { display.mode }.getOrNull()
    val widthPx = mode?.physicalWidth?.takeIf { it > 0 } ?: metrics.widthPixels
    val heightPx = mode?.physicalHeight?.takeIf { it > 0 } ?: metrics.heightPixels
    return DisplayDescriptor(
        displayId = display.displayId,
        name = display.name.orEmpty(),
        widthPx = widthPx,
        heightPx = heightPx,
        densityDpi = metrics.densityDpi,
        flags = display.flags,
        isPresentationCapable = isPresentationCapable,
        xdpi = metrics.xdpi
    )
}

private fun resolvePresentationOwners(context: Context, hostView: View): PresentationOwners {
    val activity = context.findActivity()
    return PresentationOwners(
        lifecycleOwner = (activity as? LifecycleOwner) ?: hostView.findViewTreeLifecycleOwner(),
        viewModelStoreOwner = (activity as? ViewModelStoreOwner) ?: hostView.findViewTreeViewModelStoreOwner(),
        savedStateRegistryOwner = (activity as? SavedStateRegistryOwner)
            ?: hostView.findViewTreeSavedStateRegistryOwner()
    )
}

private fun attachPresentationOwners(view: View, owners: PresentationOwners) {
    owners.lifecycleOwner?.let { view.setViewTreeLifecycleOwner(it) }
    owners.viewModelStoreOwner?.let { view.setViewTreeViewModelStoreOwner(it) }
    owners.savedStateRegistryOwner?.let { view.setViewTreeSavedStateRegistryOwner(it) }
}

private fun showPresentationSafely(presentation: Presentation) {
    if (!presentation.isShowing) {
        runCatching { presentation.show() }
            .onFailure { error ->
                Log.w(TAG, "Failed to show secondary presentation", error)
            }
    }
}

private fun dismissPresentationSafely(presentation: Presentation) {
    runCatching { presentation.dismiss() }
        .onFailure { error ->
            Log.w(TAG, "Failed to dismiss secondary presentation", error)
        }
}

private tailrec fun Context.findActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
