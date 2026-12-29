/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.feedback

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.platform.MonotonicClock
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.LockSupport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

val LocalKeySoundStyle = staticCompositionLocalOf { KeySoundStyle.MECHANICAL }
val LocalBandInstrumentConfig = staticCompositionLocalOf { BandInstrumentConfig() }
val LocalKeyFeedbackController = staticCompositionLocalOf<KeyFeedbackController?> { null }
val LocalKeyMotionSuppressed = compositionLocalOf { false }

/**
 * Pure-Kotlin state machine driving smooth combo pitch escalation for [KeySoundStyle.ARCADE_COMBO]:
 * - Rapid non-repeat key strikes within [windowNs] (`<= 220ms`) step playback rate from `1.00f` up to `1.18f`.
 * - Idle gaps `> 220ms`, [KeySoundSlot.ENTER_HEAVY] confirmations, or non-combo styles reset the streak cleanly.
 * - Key repeats and candidate/flick chimes do not advance the combo streak.
 */
internal class ComboPitchEscalator(
    private val windowNs: Long = DEFAULT_COMBO_WINDOW_NS,
    private val maxSteps: Int = DEFAULT_MAX_STEPS,
    private val stepIncrement: Float = DEFAULT_STEP_INCREMENT
) {
    private var streak = 0
    private var lastStrikeNs = Long.MIN_VALUE

    val currentStep: Int
        @Synchronized get() = streak

    @Synchronized
    fun nextRate(nowNs: Long, style: KeySoundStyle, slot: KeySoundSlot): Float {
        if (style != KeySoundStyle.ARCADE_COMBO || slot == KeySoundSlot.ENTER_HEAVY) {
            streak = 0
            lastStrikeNs = Long.MIN_VALUE
            return 1.0f
        }
        val withinWindow = lastStrikeNs != Long.MIN_VALUE &&
            nowNs >= lastStrikeNs &&
            (nowNs - lastStrikeNs) <= windowNs
        streak = if (withinWindow) {
            (streak + 1).coerceAtMost(maxSteps)
        } else {
            0
        }
        lastStrikeNs = nowNs
        return (1.0f + streak * stepIncrement).coerceAtMost(MAX_COMBO_RATE)
    }

    @Synchronized
    fun reset() {
        streak = 0
        lastStrikeNs = Long.MIN_VALUE
    }

    companion object {
        const val DEFAULT_COMBO_WINDOW_NS = 220_000_000L
        const val DEFAULT_MAX_STEPS = 9
        const val DEFAULT_STEP_INCREMENT = 0.02f
        const val MAX_COMBO_RATE = 1.18f
    }
}

private data class SoundCacheKey(
    val style: KeySoundStyle,
    val slot: KeySoundSlot
)

private data class SoundTriggerSpec(
    val slot: KeySoundSlot,
    val style: KeySoundStyle,
    val volume: Float,
    val baseRate: Float,
    val minGapNs: Long,
    val useComboEscalation: Boolean = false
)

private data class PendingHapticRequest(
    val profileIndex: Int,
    val strengthIndex: Int
)

/**
 * Offloads all `Vibrator` Binder queries and `vibrate()` IPCs onto a single daemon thread with
 * pre-cached `3 x 100` [VibrationEffect] entries so typing on the Main UI thread executes zero Binder calls.
 */
internal class AsyncHapticDriver(
    context: Context,
    private val fallbackView: View? = null
) : KeyHapticBackend {
    private val appContext = context.applicationContext
    private val pendingRequest = AtomicReference<PendingHapticRequest?>(null)
    private val released = AtomicBoolean(false)
    private val hardwareAvailable = AtomicBoolean(true)

    @Volatile
    private var workerThread: Thread? = null

    init {
        val thread = Thread(::runHapticLoop, HAPTIC_THREAD_NAME).apply {
            isDaemon = true
        }
        workerThread = thread
        thread.start()
    }

    override fun trigger(profile: KeyFeedbackProfile, strength: Int): Boolean {
        if (released.get() || !hardwareAvailable.get() || strength <= 0) return false
        pendingRequest.set(
            PendingHapticRequest(
                profileIndex = profile.ordinal.coerceIn(0, PROFILE_COUNT - 1),
                strengthIndex = (strength.coerceIn(1, STRENGTH_COUNT) - 1)
            )
        )
        LockSupport.unpark(workerThread)
        return true
    }

    override fun performFallbackTap() {
        if (released.get()) return
        fallbackView?.performHapticFeedback(
            HapticFeedbackConstants.KEYBOARD_TAP,
            HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
        )
    }

    override fun release() {
        if (released.compareAndSet(false, true)) {
            pendingRequest.set(null)
            LockSupport.unpark(workerThread)
        }
    }

    private fun runHapticLoop() {
        val vib = resolveVibrator(appContext)
        if (vib == null || runCatching { vib.hasVibrator() }.getOrDefault(false).not()) {
            hardwareAvailable.set(false)
            pendingRequest.set(null)
            return
        }
        val effectsTable = buildEffectTable(vib)
        while (!released.get()) {
            val req = pendingRequest.getAndSet(null)
            if (req == null) {
                LockSupport.park()
                continue
            }
            val effect = effectsTable[req.profileIndex][req.strengthIndex]
            runCatching { vib.vibrate(effect) }
        }
    }

    private fun resolveVibrator(context: Context): Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()

    private fun buildEffectTable(vib: Vibrator): Array<Array<VibrationEffect>> {
        val probe = probeMotorCapabilities(vib)
        val tier = HapticEffectPlanner.resolveMotorTier(probe)
        return Array(PROFILE_COUNT) { pIdx ->
            val profile = KeyFeedbackProfile.entries[pIdx]
            Array(STRENGTH_COUNT) { sIdx ->
                buildSingleEffect(
                    profile = profile,
                    strength = sIdx + 1,
                    tier = tier,
                    supportsLowTick = probe.supportsLowTickPrimitive
                )
            }
        }
    }

    private fun probeMotorCapabilities(vib: Vibrator): HapticCapabilityProbe {
        val hasAmplitude = runCatching { vib.hasAmplitudeControl() }.getOrDefault(false)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return HapticCapabilityProbe(
                sdkInt = Build.VERSION.SDK_INT,
                supportsTickAndClickPrimitives = false,
                supportsLowTickPrimitive = false,
                minPrimitiveDurationMs = 0,
                hasAmplitudeControl = hasAmplitude
            )
        }
        return probeApi31MotorCapabilities(vib, hasAmplitude)
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun probeApi31MotorCapabilities(vib: Vibrator, hasAmplitude: Boolean): HapticCapabilityProbe {
        val tickClickSupported = runCatching {
            vib.areAllPrimitivesSupported(
                VibrationEffect.Composition.PRIMITIVE_TICK,
                VibrationEffect.Composition.PRIMITIVE_CLICK
            )
        }.getOrDefault(false)
        val minTickClickDuration = if (tickClickSupported) {
            runCatching {
                vib.getPrimitiveDurations(
                    VibrationEffect.Composition.PRIMITIVE_TICK,
                    VibrationEffect.Composition.PRIMITIVE_CLICK
                ).minOrNull() ?: 0
            }.getOrDefault(0)
        } else {
            0
        }
        val lowTickDurationOk = if (minTickClickDuration > 0) {
            val lowSupported = runCatching {
                vib.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_LOW_TICK)
            }.getOrDefault(false)
            lowSupported && runCatching {
                (vib.getPrimitiveDurations(VibrationEffect.Composition.PRIMITIVE_LOW_TICK).firstOrNull() ?: 0) > 0
            }.getOrDefault(false)
        } else {
            false
        }
        return HapticCapabilityProbe(
            sdkInt = Build.VERSION.SDK_INT,
            supportsTickAndClickPrimitives = tickClickSupported,
            supportsLowTickPrimitive = lowTickDurationOk,
            minPrimitiveDurationMs = minTickClickDuration,
            hasAmplitudeControl = hasAmplitude
        )
    }

    private fun buildSingleEffect(
        profile: KeyFeedbackProfile,
        strength: Int,
        tier: HapticMotorTier,
        supportsLowTick: Boolean
    ): VibrationEffect = when (tier) {
        HapticMotorTier.PRIMITIVES_API31 -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val spec = HapticEffectPlanner.resolvePrimitiveSpec(
                    profile = profile,
                    strength = strength,
                    supportsLowTick = supportsLowTick
                )
                VibrationEffect.startComposition()
                    .addPrimitive(spec.primitiveId, spec.scale)
                    .compose()
            } else {
                VibrationEffect.createOneShot(
                    HapticEffectPlanner.resolveDurationOneShotMs(profile, strength),
                    VibrationEffect.DEFAULT_AMPLITUDE
                )
            }
        }
        HapticMotorTier.AMPLITUDE_ONESHOT -> {
            val spec = HapticEffectPlanner.resolveAmplitudeOneShotSpec(profile, strength)
            VibrationEffect.createOneShot(spec.durationMs, spec.amplitude)
        }
        HapticMotorTier.DURATION_ONESHOT -> {
            val ms = HapticEffectPlanner.resolveDurationOneShotMs(profile, strength)
            VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE)
        }
    }

    companion object {
        private const val HAPTIC_THREAD_NAME = "DuoShell-KeyHaptic"
        private const val PROFILE_COUNT = 3
        private const val STRENGTH_COUNT = HapticEffectPlanner.MAX_STRENGTH
    }
}

/**
 * Zero-latency tactile & acoustic feedback controller for DuoShell's dual-thumb matrices:
 * 1. Acoustic: Mixes cached/procedural `44.1 kHz` PCM banks in software on a dedicated `URGENT_AUDIO`
 *    stream thread into a single persistent low-latency `48 kHz` `AudioTrack` (`USAGE_GAME`),
 *    eliminating `SoundPool` fast-mixer denials and main-thread `AudioTrack` Binder stalls.
 * 2. Haptic: Dispatches pre-cached linear-actuator waveforms on a dedicated haptic daemon thread
 *    with zero main-thread Binder IPC.
 */
class KeyFeedbackController internal constructor(
    private val hapticBackend: KeyHapticBackend,
    audioBackendFactory: (sampleResolver: (KeySoundStyle, KeySoundSlot) -> ShortArray) -> KeyAudioNoteBackend,
    private val cacheDir: File? = null,
    private val nanoClockNs: () -> Long = MonotonicClock::nowNanos,
    preloadAsync: Boolean = true
) {
    constructor(
        context: Context,
        fallbackView: View? = null
    ) : this(
        hapticBackend = AsyncHapticDriver(context.applicationContext, fallbackView),
        audioBackendFactory = { resolver -> StreamingKeyAudioDriver(context.applicationContext, resolver) },
        cacheDir = File(context.applicationContext.cacheDir, CACHE_DIR_NAME),
        nanoClockNs = MonotonicClock::nowNanos,
        preloadAsync = true
    )

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val released = AtomicBoolean(false)
    private val pcmBank = ConcurrentHashMap<SoundCacheKey, ShortArray>()
    private val scheduledDiskWrites = ConcurrentHashMap.newKeySet<SoundCacheKey>()
    private val lastStrikeBySignature = ConcurrentHashMap<Long, Long>()
    private val lastHapticNs = AtomicLong(Long.MIN_VALUE)
    private val comboEscalator = ComboPitchEscalator()

    private val audioDriver = audioBackendFactory(::loadOrSynthesizePcm)

    init {
        if (preloadAsync) {
            ioScope.launch {
                preloadSoundBank()
            }
        }
    }

    private fun preloadSoundBank() {
        runCatching {
            val dir = cacheDir
            if (dir != null) {
                dir.parentFile?.let { parent ->
                    File(parent, "key_sfx_v1").deleteRecursively()
                    File(parent, "key_sfx_v2").deleteRecursively()
                }
                dir.mkdirs()
                cleanupTempCacheFiles(dir)
            }
            for (style in KeySoundStyle.entries) {
                for (slot in KeySoundSynthesizer.slotsForStyle(style)) {
                    if (released.get()) return
                    preloadSlot(style, slot)
                }
            }
        }
    }

    private fun preloadSlot(style: KeySoundStyle, slot: KeySoundSlot) {
        val coercedSlot = KeySoundPitchRouter.coerceSlotForStyle(slot, style)
        val key = SoundCacheKey(style, coercedSlot)
        val wavFile = wavFileFor(style, coercedSlot)
        val existingPcm = pcmBank[key]
        if (existingPcm != null) {
            if (wavFile != null && !KeySoundSynthesizer.isValidCachedWavFile(wavFile)) {
                KeySoundSynthesizer.writeWavAtomically(wavFile, KeySoundSynthesizer.encodePcm16ToWav(existingPcm))
            }
            return
        }
        val diskPcm = wavFile?.let(KeySoundSynthesizer::decodeWavPcm16OrNull)
        val pcm = diskPcm ?: KeySoundSynthesizer.synthesizePcm16(coercedSlot, style).also { fresh ->
            if (wavFile != null) {
                KeySoundSynthesizer.writeWavAtomically(wavFile, KeySoundSynthesizer.encodePcm16ToWav(fresh))
            }
        }
        pcmBank.putIfAbsent(key, pcm)
    }

    private fun loadOrSynthesizePcm(style: KeySoundStyle, slot: KeySoundSlot): ShortArray {
        val coercedSlot = KeySoundPitchRouter.coerceSlotForStyle(slot, style)
        val key = SoundCacheKey(style, coercedSlot)
        pcmBank[key]?.let { return it }

        val wavFile = wavFileFor(style, coercedSlot)
        val diskPcm = wavFile?.let(KeySoundSynthesizer::decodeWavPcm16OrNull)
        val resolved = if (diskPcm != null) {
            diskPcm
        } else {
            val fresh = KeySoundSynthesizer.synthesizePcm16(coercedSlot, style)
            if (wavFile != null) {
                scheduleWavCacheWrite(wavFile, fresh, key)
            }
            fresh
        }
        return pcmBank.putIfAbsent(key, resolved) ?: resolved
    }

    private fun scheduleWavCacheWrite(wavFile: File, pcm: ShortArray, key: SoundCacheKey) {
        val dir = cacheDir ?: return
        if (released.get() || !scheduledDiskWrites.add(key)) return
        ioScope.launch {
            runCatching {
                if (!released.get()) {
                    dir.mkdirs()
                    KeySoundSynthesizer.writeWavAtomically(wavFile, KeySoundSynthesizer.encodePcm16ToWav(pcm))
                }
            }
        }
    }

    private fun wavFileFor(style: KeySoundStyle, slot: KeySoundSlot): File? =
        cacheDir?.let { File(it, "${style.name.lowercase()}_${slot.name.lowercase()}.wav") }

    private fun cleanupTempCacheFiles(dir: File) {
        dir.listFiles()?.forEach { file ->
            if (file.name.endsWith(".tmp")) {
                file.delete()
            }
        }
    }

    @Suppress("LongParameterList")
    fun onKeyPress(
        spec: KeySpec,
        hapticEnabled: Boolean,
        hapticStrength: Int,
        soundEnabled: Boolean,
        soundVolume: Float,
        soundStyle: KeySoundStyle = KeySoundStyle.MECHANICAL,
        bandConfig: BandInstrumentConfig = BandInstrumentConfig()
    ) {
        val profile = KeySoundSynthesizer.classifyKey(spec)
        if (hapticEnabled && hapticStrength > 0) {
            triggerHaptic(profile = profile, strength = hapticStrength, minGapNs = 8_000_000L)
        }
        if (soundEnabled) {
            val resolved = KeySoundSynthesizer.resolveSoundTrigger(
                spec = spec,
                soundStyle = soundStyle,
                bandConfig = bandConfig
            )
            triggerSound(
                SoundTriggerSpec(
                    slot = resolved.slot,
                    style = resolved.style,
                    volume = soundVolume,
                    baseRate = resolved.rate,
                    minGapNs = 1_500_000L,
                    useComboEscalation = resolved.style == KeySoundStyle.ARCADE_COMBO
                )
            )
        }
    }

    @Suppress("LongParameterList")
    fun onFlickOrSelect(
        hapticEnabled: Boolean,
        hapticStrength: Int,
        soundEnabled: Boolean,
        soundVolume: Float,
        soundStyle: KeySoundStyle = KeySoundStyle.MECHANICAL,
        spec: KeySpec? = null,
        effectiveAction: String? = null,
        bandConfig: BandInstrumentConfig = BandInstrumentConfig()
    ) {
        if (hapticEnabled && hapticStrength > 0) {
            triggerHaptic(
                profile = KeyFeedbackProfile.MODIFIER,
                strength = hapticStrength,
                minGapNs = 12_000_000L
            )
        }
        if (soundEnabled) {
            val resolved = KeySoundSynthesizer.resolveSoundTrigger(
                spec = spec,
                soundStyle = soundStyle,
                bandConfig = bandConfig,
                effectiveAction = effectiveAction,
                isFlick = true
            )
            val pitchedFlick = resolved.style.isMusical && resolved.zone != KeyInstrumentZone.FUNCTION
            val gain = if (pitchedFlick) soundVolume else (soundVolume * 0.85f).coerceIn(0.05f, 1.0f)
            triggerSound(
                SoundTriggerSpec(
                    slot = resolved.slot,
                    style = resolved.style,
                    volume = gain,
                    baseRate = resolved.rate,
                    minGapNs = 2_500_000L
                )
            )
        }
    }

    @Suppress("LongParameterList")
    fun onKeyRepeat(
        spec: KeySpec,
        hapticEnabled: Boolean,
        hapticStrength: Int,
        soundEnabled: Boolean,
        soundVolume: Float,
        soundStyle: KeySoundStyle = KeySoundStyle.MECHANICAL,
        bandConfig: BandInstrumentConfig = BandInstrumentConfig()
    ) {
        if (hapticEnabled && hapticStrength > 0) {
            triggerHaptic(
                profile = KeyFeedbackProfile.MODIFIER,
                strength = HapticEffectPlanner.softenSecondaryStrength(hapticStrength),
                minGapNs = 30_000_000L
            )
        }
        if (soundEnabled) {
            val effectiveStyle = if (soundStyle.isBandMode) {
                bandConfig.styleFor(KeySoundSynthesizer.classifyInstrumentZone(spec))
            } else {
                soundStyle
            }
            val slot = if (effectiveStyle.isMelodyInstrument) KeySoundSlot.MODIFIER_LIGHT else KeySoundSlot.MODIFIER
            triggerSound(
                SoundTriggerSpec(
                    slot = slot,
                    style = effectiveStyle,
                    volume = (soundVolume * 0.55f).coerceIn(0.04f, 1.0f),
                    baseRate = if (spec.action == "BACKSPACE") 0.96f else 1.02f,
                    minGapNs = 30_000_000L
                )
            )
        }
    }

    @Suppress("LongParameterList")
    fun playPreview(
        style: KeySoundStyle,
        volume: Float = 0.70f,
        slot: KeySoundSlot = KeySoundSlot.ALPHA,
        degreeIndex: Int? = null,
        bandConfig: BandInstrumentConfig = BandInstrumentConfig(),
        previewStep: Int = 0
    ) {
        if (style.isBandMode) {
            playBandPreview(volume = volume, bandConfig = bandConfig, previewStep = previewStep)
            return
        }
        val (targetSlot, targetRate) = resolvePreviewTarget(
            style = style,
            slot = slot,
            degreeIndex = degreeIndex,
            previewStep = previewStep
        )
        triggerSound(
            SoundTriggerSpec(
                slot = targetSlot,
                style = style,
                volume = volume,
                baseRate = targetRate,
                minGapNs = 10_000_000L
            )
        )
    }

    private fun playBandPreview(volume: Float, bandConfig: BandInstrumentConfig, previewStep: Int) {
        val zones = KeyInstrumentZone.entries
        val zone = zones[previewStep.mod(zones.size)]
        val zoneStyle = bandConfig.styleFor(zone)
        val zoneStep = when (zone) {
            KeyInstrumentZone.LETTER -> 2
            KeyInstrumentZone.NUMBER -> 4
            KeyInstrumentZone.SYMBOL -> 6
            KeyInstrumentZone.FUNCTION -> 3
        }
        val zoneSlot = when {
            zone != KeyInstrumentZone.FUNCTION -> KeySoundSlot.ALPHA
            zoneStyle == KeySoundStyle.ACOUSTIC_DRUM_KIT -> KeySoundSlot.ENTER_HEAVY
            zoneStyle.isMelodyInstrument -> KeySoundSlot.ENTER_CHORD
            else -> KeySoundSlot.ALPHA
        }
        playPreview(
            style = zoneStyle,
            volume = volume,
            slot = zoneSlot,
            bandConfig = bandConfig,
            previewStep = zoneStep
        )
    }

    private fun resolvePreviewTarget(
        style: KeySoundStyle,
        slot: KeySoundSlot,
        degreeIndex: Int?,
        previewStep: Int
    ): Pair<KeySoundSlot, Float> = when {
        style.isMelodyInstrument && degreeIndex != null -> {
            val pitch = KeySoundSynthesizer.resolvePitchForDegree(degreeIndex, style)
            pitch.slot to pitch.rate
        }
        style.isMelodyInstrument && slot == KeySoundSlot.ALPHA -> {
            val scale = KeySoundSynthesizer.scaleForStyle(style) ?: KeyMusicalScale.MAJOR
            val arpeggio = if (scale == KeyMusicalScale.PENTATONIC) {
                PENTATONIC_PREVIEW_DEGREES
            } else {
                MAJOR_PREVIEW_DEGREES
            }
            val deg = arpeggio[previewStep.mod(arpeggio.size)]
            val pitch = KeySoundSynthesizer.resolvePitchForDegree(deg, style)
            pitch.slot to pitch.rate
        }
        style == KeySoundStyle.ACOUSTIC_DRUM_KIT && slot == KeySoundSlot.ALPHA -> {
            DRUM_PREVIEW_SLOTS[previewStep.mod(DRUM_PREVIEW_SLOTS.size)] to 1.0f
        }
        else -> slot to 1.0f
    }

    fun onTrackpadTick(hapticEnabled: Boolean, hapticStrength: Int) {
        if (!hapticEnabled || hapticStrength <= 0) return
        triggerHaptic(
            profile = KeyFeedbackProfile.MODIFIER,
            strength = HapticEffectPlanner.softenSecondaryStrength(hapticStrength),
            minGapNs = 22_000_000L
        )
    }

    fun previewHapticStrength(strength: Int) {
        val clean = strength.coerceIn(0, HapticEffectPlanner.MAX_STRENGTH)
        if (clean <= 0 || released.get()) return
        val now = nanoClockNs()
        if (!released.get()) {
            lastHapticNs.set(now)
            dispatchHapticIfActive(profile = KeyFeedbackProfile.ALPHA, strength = clean)
        }
    }

    private fun triggerSound(request: SoundTriggerSpec) {
        if (released.get()) return
        val coercedSlot = KeySoundPitchRouter.coerceSlotForStyle(request.slot, request.style)
        val signature = buildStrikeSignature(request.style, coercedSlot, request.baseRate)
        val now = nanoClockNs()
        val prevForSig = lastStrikeBySignature[signature]
        if (prevForSig != null && (now - prevForSig) < request.minGapNs) return
        if (lastStrikeBySignature.size >= MAX_SIGNATURE_ENTRIES) {
            lastStrikeBySignature.clear()
        }
        lastStrikeBySignature[signature] = now

        val effectiveRate = if (request.useComboEscalation && request.style == KeySoundStyle.ARCADE_COMBO) {
            comboEscalator.nextRate(nowNs = now, style = request.style, slot = coercedSlot)
        } else {
            if (request.style != KeySoundStyle.ARCADE_COMBO) {
                comboEscalator.reset()
            }
            request.baseRate
        }
        val gain = request.volume.coerceIn(0.05f, 1.0f)
        audioDriver.enqueue(
            style = request.style,
            slot = coercedSlot,
            gain = gain,
            rate = effectiveRate
        )
    }

    private fun buildStrikeSignature(style: KeySoundStyle, slot: KeySoundSlot, baseRate: Float): Long {
        val styleBits = style.ordinal.toLong() shl 40
        val slotBits = slot.ordinal.toLong() shl 32
        val rateBits = baseRate.toRawBits().toLong() and UINT32_MASK
        return styleBits or slotBits or rateBits
    }

    private fun triggerHaptic(profile: KeyFeedbackProfile, strength: Int, minGapNs: Long) {
        if (strength <= 0 || released.get()) return
        val now = nanoClockNs()
        val prev = lastHapticNs.get()
        val debounced = prev != Long.MIN_VALUE && now - prev < minGapNs
        if (debounced || released.get() || !lastHapticNs.compareAndSet(prev, now)) return
        dispatchHapticIfActive(profile = profile, strength = strength)
    }

    private fun dispatchHapticIfActive(profile: KeyFeedbackProfile, strength: Int) {
        if (!released.get() && !hapticBackend.trigger(profile = profile, strength = strength) && !released.get()) {
            hapticBackend.performFallbackTap()
        }
    }

    fun release() {
        if (released.compareAndSet(false, true)) {
            ioScope.cancel()
            audioDriver.release()
            hapticBackend.release()
            pcmBank.clear()
        }
    }

    companion object {
        private const val CACHE_DIR_NAME = "key_sfx_v3"
        private const val MAX_SIGNATURE_ENTRIES = 256
        private const val UINT32_MASK = 0xFFFF_FFFFL
        private val PENTATONIC_PREVIEW_DEGREES = intArrayOf(5, 6, 7, 8, 9, 10, 11, 12)
        private val MAJOR_PREVIEW_DEGREES = intArrayOf(7, 9, 11, 14, 16, 18, 16, 14)
        private val DRUM_PREVIEW_SLOTS = listOf(
            KeySoundSlot.STABILIZED,
            KeySoundSlot.DRUM_RIMSHOT,
            KeySoundSlot.ALPHA,
            KeySoundSlot.ENTER_HEAVY
        )
    }
}

@Composable
fun rememberKeyFeedbackController(): KeyFeedbackController {
    val context = LocalContext.current
    val view = LocalView.current
    val controller = remember(context) { KeyFeedbackController(context, view) }
    DisposableEffect(controller) {
        onDispose {
            controller.release()
        }
    }
    return controller
}
