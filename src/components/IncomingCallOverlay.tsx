import { useEffect, useState } from "react";
import { Phone, PhoneOff, Volume2 } from "lucide-react";
import type { IncomingCallPayload } from "../types/reminder";
import {
  buildAnnouncementText,
  ringtonePlayer,
  speakText,
  stopSpeech,
} from "../services/speech";

interface IncomingCallOverlayProps {
  call: IncomingCallPayload;
  onAnswered?: () => void;
  onEnded?: (wasAnswered: boolean, durationSeconds: number) => void;
  onClose: () => void;
}

function formatDuration(seconds: number): string {
  const mins = String(Math.floor(seconds / 60)).padStart(2, "0");
  const secs = String(seconds % 60).padStart(2, "0");
  return `${mins}:${secs}`;
}

export function IncomingCallOverlay({
  call,
  onAnswered,
  onEnded,
  onClose,
}: IncomingCallOverlayProps) {
  const [answered, setAnswered] = useState(false);
  const [elapsed, setElapsed] = useState(0);
  const [speakingStatus, setSpeakingStatus] = useState<
    "waiting" | "speaking" | "done"
  >("waiting");

  const spokenText = buildAnnouncementText(call.title, call.spokenMessage, call.firstName);

  useEffect(() => {
    if (!answered) {
      ringtonePlayer.start();
    } else {
      ringtonePlayer.stop();
    }
    return () => {
      ringtonePlayer.stop();
    };
  }, [answered]);

  useEffect(() => {
    return () => {
      stopSpeech();
      ringtonePlayer.stop();
    };
  }, []);

  useEffect(() => {
    if (!answered) return;

    const timerId = window.setInterval(() => {
      setElapsed((prev) => prev + 1);
    }, 1000);

    const speakTimeout = window.setTimeout(() => {
      setSpeakingStatus("speaking");
      const started = speakText(spokenText, {
        rate: 0.95,
        pitch: 1.0,
        onEnd: () => setSpeakingStatus("done"),
        onError: () => setSpeakingStatus("done"),
      });
      if (!started) {
        setSpeakingStatus("done");
      }
    }, 1000);

    return () => {
      window.clearInterval(timerId);
      window.clearTimeout(speakTimeout);
    };
  }, [answered, spokenText]);

  const handleAnswer = () => {
    ringtonePlayer.stop();
    setAnswered(true);
    onAnswered?.();
  };

  const handleDeclineOrEnd = () => {
    ringtonePlayer.stop();
    stopSpeech();
    onEnded?.(answered, elapsed);
    onClose();
  };

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label={`Incoming reminder call: ${call.title}`}
      className="fixed inset-0 z-50 flex flex-col justify-between bg-[#19191D] px-6 py-12 text-white"
    >
      <div className="mx-auto flex w-full max-w-md flex-col items-center pt-10 text-center">
        <p className="text-sm font-medium text-white/70">
          {answered ? "Reminder Call Active" : "Incoming Reminder Call"}
        </p>

        <h2 className="mt-4 text-3xl font-bold tracking-tight text-white">
          {call.title}
        </h2>

        <p className="font-mono-tabular mt-2 text-sm text-white/65">
          {answered ? formatDuration(elapsed) : "Local reminder alert"}
        </p>

        {answered && (
          <div className="mt-10 w-full rounded-[18px] border border-white/10 bg-white/5 p-5 text-left">
            <div className="flex items-center gap-2 text-xs font-medium text-white/70">
              <Volume2 className="h-4 w-4 text-[#3478F6]" />
              <span>
                {speakingStatus === "waiting" && "Connecting voice alert..."}
                {speakingStatus === "speaking" && "Speaking reminder..."}
                {speakingStatus === "done" && "Spoken alert finished"}
              </span>
            </div>
            <p className="mt-2.5 text-sm leading-relaxed text-white/90">
              {spokenText}
            </p>
          </div>
        )}
      </div>

      <div className="mx-auto flex w-full max-w-sm items-center justify-around pb-8">
        {!answered ? (
          <>
            <div className="flex flex-col items-center gap-2">
              <button
                type="button"
                onClick={handleDeclineOrEnd}
                aria-label="Decline"
                className="flex h-16 w-16 items-center justify-center rounded-full bg-red-600 text-white shadow-lg transition-transform hover:bg-red-500 active:scale-95 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-white"
              >
                <PhoneOff className="h-7 w-7" />
              </button>
              <span className="text-xs font-medium text-white/80">Decline</span>
            </div>

            <div className="flex flex-col items-center gap-2">
              <button
                type="button"
                onClick={handleAnswer}
                aria-label="Answer"
                className="flex h-16 w-16 items-center justify-center rounded-full bg-emerald-600 text-white shadow-lg transition-transform hover:bg-emerald-500 active:scale-95 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-white"
              >
                <Phone className="h-7 w-7" />
              </button>
              <span className="text-xs font-medium text-white/80">Answer</span>
            </div>
          </>
        ) : (
          <div className="flex flex-col items-center gap-2">
            <button
              type="button"
              onClick={handleDeclineOrEnd}
              aria-label="End call"
              className="flex h-16 w-16 items-center justify-center rounded-full bg-red-600 text-white shadow-lg transition-transform hover:bg-red-500 active:scale-95 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-white"
            >
              <PhoneOff className="h-7 w-7" />
            </button>
            <span className="text-xs font-medium text-white/80">End call</span>
          </div>
        )}
      </div>
    </div>
  );
}
