import { useEffect, useRef, useState } from "react";
import { ArrowRight, Check } from "lucide-react";
import { playWheelTickSound, warmUpAudio, triggerAddSuccessHaptic } from "../services/soundEffects";

interface SwipeRightButtonProps {
  label: string;
  activeLabel?: string;
  doneLabel?: string;
  trackColorClass?: string;
  knobColorClass?: string;
  delayMs?: number;
  hapticOnComplete?: boolean;
  onComplete: () => void;
  onBeforeComplete?: () => boolean;
}

export function SwipeRightButton({
  label,
  activeLabel = "Opening...",
  doneLabel = "Done",
  trackColorClass = "bg-[#F97316]",
  knobColorClass = "text-[#F97316]",
  delayMs = 150,
  hapticOnComplete = true,
  onComplete,
  onBeforeComplete,
}: SwipeRightButtonProps) {
  const sliderTrackRef = useRef<HTMLDivElement | null>(null);
  const startClientXRef = useRef(0);
  const startDragXRef = useRef(0);
  const completionTimerRef = useRef<number | null>(null);
  const onCompleteRef = useRef(onComplete);
  const onBeforeCompleteRef = useRef(onBeforeComplete);

  const [dragX, setDragX] = useState(0);
  const [dragProgress, setDragProgress] = useState(0);
  const [isDragging, setIsDragging] = useState(false);
  const [slideStatus, setSlideStatus] = useState<"idle" | "waiting" | "done">(
    "idle"
  );

  const KNOB_SIZE = 48;
  const TRACK_PAD = 5;

  useEffect(() => {
    onCompleteRef.current = onComplete;
    onBeforeCompleteRef.current = onBeforeComplete;
  }, [onComplete, onBeforeComplete]);

  useEffect(() => {
    return () => {
      if (completionTimerRef.current !== null) {
        window.clearTimeout(completionTimerRef.current);
      }
    };
  }, []);

  const getMaxDragX = (): number => {
    const width = sliderTrackRef.current?.clientWidth ?? 0;
    return Math.max(0, width - KNOB_SIZE - TRACK_PAD * 2);
  };

  const triggerSlideComplete = (maxDragX: number) => {
    if (slideStatus !== "idle") return;
    if (onBeforeCompleteRef.current && !onBeforeCompleteRef.current()) {
      setIsDragging(false);
      setDragX(0);
      setDragProgress(0);
      return;
    }
    setIsDragging(false);
    setDragX(maxDragX);
    setDragProgress(1);
    setSlideStatus("waiting");
    if (hapticOnComplete) triggerAddSuccessHaptic();
    playWheelTickSound("up");
    completionTimerRef.current = window.setTimeout(() => {
      setSlideStatus("done");
      onCompleteRef.current();
    }, delayMs);
  };

  const handleKnobPointerDown = (e: React.PointerEvent<HTMLDivElement>) => {
    if (slideStatus !== "idle") return;
    warmUpAudio();
    e.currentTarget.setPointerCapture(e.pointerId);
    startClientXRef.current = e.clientX;
    startDragXRef.current = dragX;
    setIsDragging(true);
  };

  const handleKnobPointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!isDragging || slideStatus !== "idle") return;
    const maxDragX = getMaxDragX();
    if (maxDragX <= 0) return;
    const delta = e.clientX - startClientXRef.current;
    const nextX = Math.max(0, Math.min(maxDragX, startDragXRef.current + delta));
    setDragX(nextX);
    setDragProgress(nextX / maxDragX);
    if (nextX >= maxDragX - 4) {
      triggerSlideComplete(maxDragX);
    }
  };

  const handleKnobPointerEnd = () => {
    if (!isDragging || slideStatus !== "idle") return;
    const maxDragX = getMaxDragX();
    if (maxDragX > 0 && dragX >= maxDragX * 0.85) {
      triggerSlideComplete(maxDragX);
    } else {
      setIsDragging(false);
      setDragX(0);
      setDragProgress(0);
    }
  };

  return (
    <div
      ref={sliderTrackRef}
      aria-label={`Swipe right to ${label}`}
      className={`relative flex h-[58px] w-full select-none items-center justify-center overflow-hidden rounded-[28px] shadow-sm ${trackColorClass}`}
    >
      <span
        className="pointer-events-none text-[15px] font-semibold text-white transition-opacity duration-150"
        style={{
          opacity:
            slideStatus === "idle"
              ? Math.max(0.2, 1 - dragProgress * 1.35)
              : 1,
        }}
      >
        {slideStatus === "idle"
          ? label
          : slideStatus === "waiting"
            ? activeLabel
            : doneLabel}
      </span>

      <div
        role="slider"
        aria-valuemin={0}
        aria-valuemax={100}
        aria-valuenow={
          slideStatus === "idle" ? Math.round(dragProgress * 100) : 100
        }
        aria-label={`Swipe right to ${label}`}
        tabIndex={0}
        onPointerDown={handleKnobPointerDown}
        onPointerMove={handleKnobPointerMove}
        onPointerUp={handleKnobPointerEnd}
        onPointerCancel={handleKnobPointerEnd}
        onKeyDown={(e) => {
          if (
            (e.key === "Enter" || e.key === " ") &&
            slideStatus === "idle"
          ) {
            e.preventDefault();
            triggerSlideComplete(getMaxDragX());
          }
        }}
        style={{
          transform:
            slideStatus === "idle" ? `translateX(${dragX}px)` : undefined,
        }}
        className={`absolute top-[5px] flex h-[48px] w-[48px] touch-none items-center justify-center rounded-full bg-white shadow-md ${knobColorClass} ${
          slideStatus === "idle"
            ? "left-[5px] cursor-grab active:cursor-grabbing"
            : "right-[5px]"
        } ${
          !isDragging && slideStatus === "idle"
            ? "transition-transform duration-200 ease-out"
            : ""
        }`}
      >
        {slideStatus === "idle" ? (
          <ArrowRight className="h-5 w-5 stroke-[2.5]" />
        ) : (
          <Check className="h-5 w-5 stroke-[2.75]" />
        )}
      </div>
    </div>
  );
}
