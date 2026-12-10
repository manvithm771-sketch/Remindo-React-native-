import type { TabId } from "../types/reminder";

let sharedAudioCtx: AudioContext | null = null;

function getAudioContext(): AudioContext | null {
  if (typeof window === "undefined") return null;
  const AudioCtx =
    window.AudioContext ||
    (window as unknown as { webkitAudioContext?: typeof AudioContext })
      .webkitAudioContext;
  if (!AudioCtx) return null;

  if (!sharedAudioCtx) {
    sharedAudioCtx = new AudioCtx();
  }
  if (sharedAudioCtx.state === "suspended") {
    void sharedAudioCtx.resume().catch(() => {});
  }
  return sharedAudioCtx;
}

const TAB_PITCH: Record<TabId, { start: number; end: number }> = {
  reminder: { start: 580, end: 410 },
  automation: { start: 660, end: 460 },
  todo: { start: 620, end: 440 },
};

export function playNavTabSound(tab: TabId): void {
  try {
    const ctx = getAudioContext();
    if (!ctx) return;

    const now = ctx.currentTime;
    const { start, end } = TAB_PITCH[tab] ?? TAB_PITCH.reminder;

    // Warm marimba-like primary body
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    osc.type = "sine";
    osc.frequency.setValueAtTime(start, now);
    osc.frequency.exponentialRampToValueAtTime(end, now + 0.06);

    gain.gain.setValueAtTime(0.001, now);
    gain.gain.linearRampToValueAtTime(0.16, now + 0.005);
    gain.gain.exponentialRampToValueAtTime(0.0008, now + 0.07);

    osc.connect(gain);
    gain.connect(ctx.destination);
    osc.start(now);
    osc.stop(now + 0.075);

    // Subtle crisp tactile click transient
    const clickOsc = ctx.createOscillator();
    const clickGain = ctx.createGain();
    clickOsc.type = "triangle";
    clickOsc.frequency.setValueAtTime(1180, now);
    clickOsc.frequency.exponentialRampToValueAtTime(640, now + 0.018);

    clickGain.gain.setValueAtTime(0.045, now);
    clickGain.gain.exponentialRampToValueAtTime(0.0008, now + 0.02);

    clickOsc.connect(clickGain);
    clickGain.connect(ctx.destination);
    clickOsc.start(now);
    clickOsc.stop(now + 0.024);
  } catch {
    // Ignore audio context restrictions gracefully
  }
}

export function warmUpAudio(): void {
  try {
    getAudioContext();
  } catch {
    // Ignore audio context restrictions gracefully
  }
}

export function playWheelTickSound(direction: "up" | "down" = "down"): void {
  try {
    const ctx = getAudioContext();
    if (!ctx) return;

    const now = ctx.currentTime;

    // Crisp mechanical wheel tick
    const tickOsc = ctx.createOscillator();
    const tickGain = ctx.createGain();
    tickOsc.type = "triangle";
    const startFreq = direction === "up" ? 1180 : 960;
    tickOsc.frequency.setValueAtTime(startFreq, now);
    tickOsc.frequency.exponentialRampToValueAtTime(420, now + 0.016);

    tickGain.gain.setValueAtTime(0.001, now);
    tickGain.gain.linearRampToValueAtTime(0.14, now + 0.002);
    tickGain.gain.exponentialRampToValueAtTime(0.0008, now + 0.02);

    tickOsc.connect(tickGain);
    tickGain.connect(ctx.destination);
    tickOsc.start(now);
    tickOsc.stop(now + 0.022);

    // Subtle tactile body thump
    const bodyOsc = ctx.createOscillator();
    const bodyGain = ctx.createGain();
    bodyOsc.type = "sine";
    bodyOsc.frequency.setValueAtTime(240, now);
    bodyOsc.frequency.exponentialRampToValueAtTime(110, now + 0.015);

    bodyGain.gain.setValueAtTime(0.08, now);
    bodyGain.gain.exponentialRampToValueAtTime(0.0008, now + 0.018);

    bodyOsc.connect(bodyGain);
    bodyGain.connect(ctx.destination);
    bodyOsc.start(now);
    bodyOsc.stop(now + 0.02);
  } catch {
    // Ignore audio context restrictions gracefully
  }
}


export function triggerTapHaptic(): void {
  try {
    if (typeof window !== "undefined" && window.RemindoNative?.vibrateTap) {
      window.RemindoNative.vibrateTap();
      return;
    }
    if (typeof navigator !== "undefined" && "vibrate" in navigator) {
      navigator.vibrate(28);
    }
  } catch {
    // Haptics are optional; never interrupt the button action.
  }
}


/** Stronger confirmation feedback for a completed right-swipe add action. */
export function triggerAddSuccessHaptic(): void {
  try {
    if (typeof window !== "undefined" && window.RemindoNative?.vibrateAddSuccess) {
      window.RemindoNative.vibrateAddSuccess();
      return;
    }
    if (typeof navigator !== "undefined" && "vibrate" in navigator) {
      navigator.vibrate(2000);
    }
  } catch {
    // Haptics are optional; never interrupt the add action.
  }
}
