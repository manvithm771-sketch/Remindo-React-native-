type NativeSpeechCallbacks = {
  onStart?: () => void;
  onEnd?: () => void;
  onError?: () => void;
};

const nativeSpeechCallbacks = new Map<string, NativeSpeechCallbacks>();
let nativeSpeechListenerReady = false;
let nativeSpeechCounter = 0;

function attachNativeSpeechListener(): void {
  if (typeof window === "undefined" || nativeSpeechListenerReady) return;
  window.addEventListener("remindo-native-speech", (event: Event) => {
    const detail = (event as CustomEvent<{ id: string; type: string }>).detail;
    if (!detail?.id) return;
    const callbacks = nativeSpeechCallbacks.get(detail.id);
    if (!callbacks) return;
    if (detail.type === "start") callbacks.onStart?.();
    else if (detail.type === "done") {
      callbacks.onEnd?.();
      nativeSpeechCallbacks.delete(detail.id);
    } else if (detail.type === "error") {
      callbacks.onError?.();
      nativeSpeechCallbacks.delete(detail.id);
    } else if (detail.type === "stopped") {
      nativeSpeechCallbacks.delete(detail.id);
    }
  });
  nativeSpeechListenerReady = true;
}

export interface EnglishVoiceOption {
  voice: SpeechSynthesisVoice;
  label: string;
  isLocal: boolean;
}

function getRegionDisplayName(langTag: string): string {
  const parts = langTag.split(/[-_]/);
  if (parts.length >= 2 && parts[1]) {
    try {
      const displayNames = new Intl.DisplayNames(["en"], { type: "region" });
      return displayNames.of(parts[1].toUpperCase()) ?? langTag;
    } catch {
      return parts[1].toUpperCase();
    }
  }
  return langTag;
}

export function getEnglishVoices(): EnglishVoiceOption[] {
  if (typeof window === "undefined" || !("speechSynthesis" in window)) {
    return [];
  }

  const allVoices = window.speechSynthesis.getVoices();
  const english = allVoices.filter((v) => v.lang.toLowerCase().startsWith("en"));

  const sorted = [...english].sort((a, b) => {
    if (a.localService !== b.localService) {
      return a.localService ? -1 : 1;
    }
    const langCmp = a.lang.localeCompare(b.lang);
    if (langCmp !== 0) return langCmp;
    return a.name.localeCompare(b.name);
  });

  const countryCounts = new Map<string, number>();
  return sorted.map((voice) => {
    const country = getRegionDisplayName(voice.lang);
    const count = (countryCounts.get(country) ?? 0) + 1;
    countryCounts.set(country, count);
    return {
      voice,
      label: `English (${country}) · Voice ${count}`,
      isLocal: voice.localService,
    };
  });
}

export function resolveSelectedVoice(): SpeechSynthesisVoice | null {
  const options = getEnglishVoices();
  if (options.length === 0) return null;

  const enInLocal = options.find(
    (opt) => opt.isLocal && opt.voice.lang.toLowerCase().startsWith("en-in")
  );
  if (enInLocal) return enInLocal.voice;

  const localAny = options.find((opt) => opt.isLocal);
  return (localAny ?? options[0]).voice;
}

export function buildAnnouncementText(title: string, customSpokenMessage?: string, firstName?: string): string {
  const hour = new Date().getHours();
  let greeting = "";
  if (hour >= 5 && hour <= 11) greeting = "Good morning!";
  else if (hour >= 12 && hour <= 16) greeting = "Good afternoon!";
  else greeting = "Good evening!";

  const spokenBody = customSpokenMessage && customSpokenMessage.trim().length > 0
    ? customSpokenMessage.trim()
    : title;

  const personalGreeting = firstName?.trim() ? `Hello ${firstName.trim()}.` : "Hello.";
  return greeting
    ? `${personalGreeting} ${greeting} ${spokenBody}`
    : `${personalGreeting} ${spokenBody}`;
}

export function speakText(
  text: string,
  options?: {
    voice?: SpeechSynthesisVoice | null;
    rate?: number;
    pitch?: number;
    onStart?: () => void;
    onEnd?: () => void;
    onError?: () => void;
  }
): boolean {
  if (typeof window === "undefined") return false;

  if (window.RemindoNative?.speakText) {
    attachNativeSpeechListener();
    const utteranceId = `remindo-web-${Date.now()}-${++nativeSpeechCounter}`;
    nativeSpeechCallbacks.set(utteranceId, {
      onStart: options?.onStart,
      onEnd: options?.onEnd,
      onError: options?.onError,
    });
    const accepted = window.RemindoNative.speakText(
      text,
      options?.rate ?? 0.95,
      options?.pitch ?? 1.0,
      utteranceId
    );
    if (accepted) return true;
    nativeSpeechCallbacks.delete(utteranceId);
  }

  if (!("speechSynthesis" in window)) return false;
  window.speechSynthesis.cancel();
  const utterance = new SpeechSynthesisUtterance(text);
  const chosenVoice = options?.voice ?? resolveSelectedVoice();
  if (chosenVoice) {
    utterance.voice = chosenVoice;
    utterance.lang = chosenVoice.lang;
  } else {
    utterance.lang = "en-IN";
  }
  utterance.rate = options?.rate ?? 0.95;
  utterance.pitch = options?.pitch ?? 1.0;

  utterance.onstart = () => options?.onStart?.();
  utterance.onend = () => options?.onEnd?.();
  utterance.onerror = () => options?.onError?.();

  window.speechSynthesis.speak(utterance);
  return true;
}

export function stopSpeech(): void {
  if (typeof window === "undefined") return;
  window.RemindoNative?.stopSpeech?.();
  if ("speechSynthesis" in window) window.speechSynthesis.cancel();
  nativeSpeechCallbacks.clear();
}

class RingtonePlayer {
  private ctx: AudioContext | null = null;
  private timer: number | null = null;

  start(): void {
    this.stop();
    if (typeof window === "undefined") return;
    const AudioCtx = window.AudioContext || (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
    if (!AudioCtx) return;

    try {
      this.ctx = new AudioCtx();
      const playBurst = () => {
        if (!this.ctx) return;
        const now = this.ctx.currentTime;
        const playTone = (freq1: number, freq2: number, start: number, dur: number) => {
          if (!this.ctx) return;
          const osc1 = this.ctx.createOscillator();
          const osc2 = this.ctx.createOscillator();
          const gain = this.ctx.createGain();
          osc1.type = "sine";
          osc2.type = "sine";
          osc1.frequency.setValueAtTime(freq1, start);
          osc2.frequency.setValueAtTime(freq2, start);

          gain.gain.setValueAtTime(0.001, start);
          gain.gain.exponentialRampToValueAtTime(0.08, start + 0.04);
          gain.gain.setValueAtTime(0.08, start + dur - 0.05);
          gain.gain.exponentialRampToValueAtTime(0.001, start + dur);

          osc1.connect(gain);
          osc2.connect(gain);
          gain.connect(this.ctx.destination);

          osc1.start(start);
          osc2.start(start);
          osc1.stop(start + dur);
          osc2.stop(start + dur);
        };

        playTone(440, 480, now, 0.4);
        playTone(440, 480, now + 0.55, 0.4);
      };

      playBurst();
      this.timer = window.setInterval(playBurst, 2400);
    } catch {
      this.stop();
    }
  }

  stop(): void {
    if (this.timer !== null) {
      window.clearInterval(this.timer);
      this.timer = null;
    }
    if (this.ctx) {
      this.ctx.close().catch(() => {});
      this.ctx = null;
    }
  }
}

export const ringtonePlayer = new RingtonePlayer();
