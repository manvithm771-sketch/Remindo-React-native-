import { useEffect, useRef, useState } from "react";
import { ArrowRight, Check, ChevronLeft } from "lucide-react";
import { playWheelTickSound, warmUpAudio, triggerAddSuccessHaptic } from "../services/soundEffects";
import type { AutomationItem } from "../types/reminder";
import { SwipeDeleteButton } from "./SwipeDeleteButton";
import { TimePickerField } from "./TimePickerField";

interface AddWeatherViewProps {
  defaultCity: string;
  item?: AutomationItem | null;
  onBack: () => void;
  onSave: (item: AutomationItem, resolvedCity: string) => void;
  onDelete?: (id: string) => void;
  onToast: (message: string) => void;
}

function generateId(): string {
  if (typeof crypto !== "undefined" && typeof crypto.randomUUID === "function") {
    return crypto.randomUUID();
  }
  return `${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
}

export function AddWeatherView({
  defaultCity,
  item,
  onBack,
  onSave,
  onDelete,
  onToast,
}: AddWeatherViewProps) {
  const [district, setDistrict] = useState(item?.city?.trim() || defaultCity.trim());
  const [districtError, setDistrictError] = useState(false);
  const [selectedHour, setSelectedHour] = useState(item?.hour ?? 8);
  const [selectedMinute, setSelectedMinute] = useState(item?.minute ?? 0);
  const [hasSelectedTime, setHasSelectedTime] = useState(Boolean(item));

  const sliderTrackRef = useRef<HTMLDivElement | null>(null);
  const startClientXRef = useRef(0);
  const startDragXRef = useRef(0);
  const completionTimerRef = useRef<number | null>(null);
  const [dragX, setDragX] = useState(0);
  const [dragProgress, setDragProgress] = useState(0);
  const [isDragging, setIsDragging] = useState(false);
  const [slideStatus, setSlideStatus] = useState<"idle" | "waiting" | "added">(
    "idle"
  );

  const KNOB_SIZE = 48;
  const TRACK_PAD = 5;

  useEffect(() => {
    return () => {
      if (completionTimerRef.current !== null) {
        window.clearTimeout(completionTimerRef.current);
      }
    };
  }, []);

  const commitWeather = () => {
    const resolvedCity = district.trim();
    if (!resolvedCity) {
      setDistrictError(true);
      onToast("Add your district properly before creating a weather report.");
      return;
    }
    setDistrictError(false);
    onSave(
      {
        id: item?.id ?? generateId(),
        type: "WEATHER",
        title: `Weather - ${resolvedCity}`,
        city: resolvedCity,
        hour: selectedHour,
        minute: selectedMinute,
        days: undefined,
        language: "en",
        enabled: true,
      },
      resolvedCity
    );
  };

  const getMaxDragX = (): number => {
    const width = sliderTrackRef.current?.clientWidth ?? 0;
    return Math.max(0, width - KNOB_SIZE - TRACK_PAD * 2);
  };

  const triggerSlideComplete = (maxDragX: number) => {
    if (!district.trim()) {
      setDistrictError(true);
      onToast("Add your district properly before creating a weather report.");
      setIsDragging(false);
      setDragX(0);
      setDragProgress(0);
      return;
    }
    if (!hasSelectedTime) {
      onToast("Please select a time.");
      setIsDragging(false);
      setDragX(0);
      setDragProgress(0);
      return;
    }
    const now = new Date();
    const currentMinute = new Date(now);
    currentMinute.setSeconds(0, 0);
    const chosenTime = new Date(now.getFullYear(), now.getMonth(), now.getDate(), selectedHour, selectedMinute, 0, 0);
    if (chosenTime.getTime() >= currentMinute.getTime() &&
        chosenTime.getTime() < currentMinute.getTime() + 1 * 60 * 1000) {
      onToast("Choose a time in the next minute or later.");
      setIsDragging(false);
      setDragX(0);
      setDragProgress(0);
      return;
    }
    setIsDragging(false);
    setDragX(maxDragX);
    setDragProgress(1);
    setSlideStatus("waiting");
    if (!item) triggerAddSuccessHaptic();
    playWheelTickSound("up");
    completionTimerRef.current = window.setTimeout(() => {
      setSlideStatus("added");
      commitWeather();
    }, 1000);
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

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
  };

  const actionLabel = item ? "Edit Weather Report" : "Add Weather Report";

  return (
    <div className="automation-sage-mist flex min-h-screen flex-col pt-3 text-[#1E2523]">
      <header className="mx-auto flex w-full max-w-3xl items-center gap-1 pl-1 pr-5 pt-6 pb-3 md:pl-2 md:pr-8">
        <button
          type="button"
          onClick={onBack}
          aria-label="Back"
          className="flex h-11 w-11 items-center justify-center rounded-xl text-black transition-colors hover:bg-black/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-black"
        >
          <ChevronLeft className="h-7 w-7" />
        </button>
        <h1 className="text-[27px] font-bold tracking-tight text-black">
          {item ? "Edit Weather Report" : "Add Weather Report"}
        </h1>
      </header>

      <main className="mx-auto w-full max-w-3xl flex-1 px-5 pt-3 pb-10 md:px-8">
        <form onSubmit={handleSubmit} className="space-y-5">
          <div className="space-y-2">
            <label htmlFor="weather-district" className="block text-[14px] font-semibold text-[#1E2523]">
              Your District
            </label>
            <input
              id="weather-district"
              type="text"
              value={district}
              onChange={(event) => {
                setDistrict(event.target.value);
                if (event.target.value.trim()) setDistrictError(false);
              }}
              placeholder="Enter your district"
              aria-invalid={districtError}
              className={"min-h-[52px] w-full rounded-2xl border bg-white/75 px-4 text-[15px] font-medium text-[#1E2523] placeholder:text-[#66736E]/70 focus:outline-none " + (districtError ? "border-red-500" : "border-[#B9D8C7] focus:border-[#4E9D80]")}
            />
            {districtError && (
              <p className="text-[12px] font-semibold text-red-600">
                Add your district properly.
              </p>
            )}
          </div>
          <TimePickerField
            label="Daily Weather Report Time"
            hour24={selectedHour}
            minute={selectedMinute}
            isEmpty={!hasSelectedTime}
            allowPastTime
            onChange={(nextH, nextM) => {
              setSelectedHour(nextH);
              setSelectedMinute(nextM);
              setHasSelectedTime(true);
            }}
          />

          <div
            ref={sliderTrackRef}
            aria-label={`Swipe to ${actionLabel}`}
            className="relative flex h-[58px] w-full select-none items-center justify-center overflow-hidden rounded-[28px] bg-[#F97316] shadow-sm"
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
                ? actionLabel
                : slideStatus === "waiting"
                  ? item
                    ? "Updating..."
                    : "Adding..."
                  : item
                    ? "Weather updated"
                     : "Weather Report added"}
            </span>

            <div
              role="slider"
              aria-valuemin={0}
              aria-valuemax={100}
              aria-valuenow={
                slideStatus === "idle" ? Math.round(dragProgress * 100) : 100
              }
              aria-label={`Swipe right to ${actionLabel}`}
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
                  slideStatus === "idle"
                    ? `translateX(${dragX}px)`
                    : undefined,
              }}
              className={`absolute top-[5px] flex h-[48px] w-[48px] touch-none items-center justify-center rounded-full bg-white text-[#F97316] shadow-md ${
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

          {item && onDelete && (
            <SwipeDeleteButton
              label="Delete Weather"
              onDeleteComplete={() => {
                onDelete(item.id);
                onToast("Weather schedule deleted.");
              }}
            />
          )}
        </form>
      </main>
    </div>
  );
}
