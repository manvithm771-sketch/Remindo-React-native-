import { useEffect, useRef, useState } from "react";
import { ArrowRight, Check, ChevronLeft } from "lucide-react";
import { playWheelTickSound, warmUpAudio, triggerAddSuccessHaptic } from "../services/soundEffects";
import type { AutomationItem } from "../types/reminder";
import { SwipeDeleteButton } from "./SwipeDeleteButton";
import { TimePickerField } from "./TimePickerField";
import { WaterQuantityField } from "./WaterQuantityField";

interface AutomationItemEditorViewProps {
  presetKind: "tablets" | "auto" | "hydration";
  item: AutomationItem | null;
  onBack: () => void;
  onSave: (item: AutomationItem) => void;
  onDelete: (id: string) => void;
  onToast: (message: string) => void;
}

function generateId(): string {
  if (typeof crypto !== "undefined" && typeof crypto.randomUUID === "function") {
    return crypto.randomUUID();
  }
  return `${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
}

function getTabletMealOptions(hour24: number): readonly string[] {
  // Show meal choices only when the selected reminder time falls in that meal window.
  if (hour24 >= 5 && hour24 < 12) {
    return ["Before Breakfast", "After Breakfast"];
  }
  if (hour24 >= 12 && hour24 < 15) {
    return ["Before Lunch", "After Lunch"];
  }
  if (hour24 >= 18 && hour24 < 23) {
    return ["Before Dinner", "After Dinner"];
  }
  // 3 PM–6 PM and 11 PM–5 AM: no meal-timing choices.
  return [];
}

export function AutomationItemEditorView({
  presetKind,
  item,
  onBack,
  onSave,
  onDelete,
  onToast,
}: AutomationItemEditorViewProps) {
  const isTablets = presetKind === "tablets";
  const isHydration = presetKind === "hydration";
  const isAutoReminder = presetKind === "auto";

  const [titleInput, setTitleInput] = useState(item?.title ?? "");
  const [noteInput, setNoteInput] = useState(
    isHydration
      ? item?.subtitle?.trim() || item?.title || ""
      : item?.subtitle ?? ""
  );
  const [fieldErrors, setFieldErrors] = useState({ title: false, description: false });
  const [selectedHour, setSelectedHour] = useState(item?.hour ?? 7);
  const [selectedMinute, setSelectedMinute] = useState(item?.minute ?? 0);
  const [hasSelectedTime, setHasSelectedTime] = useState(Boolean(item));
  const [mealTiming, setMealTiming] = useState<string>(() => {
    if (!isTablets) return "";
    const initialOptions = getTabletMealOptions(item?.hour ?? 7);
    if (!initialOptions) return "";
    const saved = item?.mealTiming?.trim() ?? "";
    return initialOptions.includes(saved) ? saved : "";
  });

  const mealOptions = isTablets
    ? getTabletMealOptions(selectedHour)
    : null;

  useEffect(() => {
    if (isTablets && mealTiming && !mealOptions?.includes(mealTiming)) {
      setMealTiming("");
    }
  }, [isTablets, mealOptions, mealTiming]);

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

  const pageTitle = item
    ? isTablets
      ? "Edit Tablet Reminder"
      : isHydration
        ? "Edit Hydration Reminder"
        : "Edit Auto Reminder"
    : isTablets
      ? "Add Tablet Reminder"
      : isHydration
        ? "Add Hydration Reminder"
        : "Add Auto Reminder";

  const actionLabel = item
    ? isTablets
      ? "Edit Tablet Reminder"
      : isHydration
        ? "Edit Hydration Reminder"
        : "Edit Auto Reminder"
    : isTablets
      ? "Add Tablet Reminder"
      : isHydration
        ? "Add Hydration Reminder"
        : "Add Auto Reminder";

  const nameLabel = isTablets ? "Tablet Name" : "Reminder Name";

  const namePlaceholder = isTablets
    ? "e.g. Aspirin Med"
    : "e.g. Morning Meditation";

  const noteLabel = isHydration ? "Quantity" : "What Remind you";

  const notePlaceholder = isHydration
    ? "e.g. 250 ml"
    : "Write what you want to be reminded about";

  const validateFields = (): {
    trimmedTitle: string;
    trimmedNote: string;
  } | null => {
    const trimmedTitle = titleInput.trim();
    const trimmedNote = noteInput.trim();

    if (isTablets) {
      const titleLetterCount = (trimmedTitle.match(/\p{L}/gu) || []).length;
      const invalidTabletName = titleLetterCount < 4;
      setFieldErrors({ title: invalidTabletName, description: false });
      if (invalidTabletName) return null;
    }

    if (isAutoReminder) {
      const titleLetterCount = (trimmedTitle.match(/\p{L}/gu) || []).length;
      const noteLetterCount = (trimmedNote.match(/\p{L}/gu) || []).length;
      const nextFieldErrors = { title: titleLetterCount < 4, description: noteLetterCount < 9 };
      setFieldErrors(nextFieldErrors);
      if (nextFieldErrors.title || nextFieldErrors.description) return null;
    }

    // Hydration quantity is mandatory: never save a reminder with an unset amount.
    if (isHydration && !trimmedNote) {
      onToast("Please set quantity.");
      return null;
    }

    if (!hasSelectedTime) {
      onToast("Please select a time.");
      return null;
    }

    const now = new Date();
    const currentMinute = new Date(now);
    currentMinute.setSeconds(0, 0);
    const chosenTime = new Date(now.getFullYear(), now.getMonth(), now.getDate(), selectedHour, selectedMinute, 0, 0);
    if (chosenTime.getTime() >= currentMinute.getTime() &&
        chosenTime.getTime() < currentMinute.getTime() + 1 * 60 * 1000) {
      onToast("Choose a time in the next minute or later.");
      return null;
    }

    if (!isHydration && !trimmedTitle) {
      onToast(isTablets ? "Enter tablet name." : "Enter reminder name.");
      return null;
    }


    if (isTablets && mealOptions && mealOptions.length > 0 &&
        !mealOptions.includes(mealTiming)) {
      onToast("Select the available before or after meal timing.");
      return null;
    }

    if (!isTablets && !isHydration && !trimmedNote) {
      onToast("Enter what you want to be reminded about.");
      return null;
    }


    return { trimmedTitle, trimmedNote };
  };

  const commitItem = (trimmedTitle: string, trimmedNote: string) => {
    try {
      const validMealTiming =
        isTablets && mealOptions && mealOptions.includes(mealTiming)
          ? mealTiming
          : "";
      onSave({
        id: item?.id ?? generateId(),
        type: "REMINDER",
        category: presetKind,
        title: isHydration ? trimmedNote : trimmedTitle,
        subtitle: isHydration || isTablets ? "" : trimmedNote,
        mealTiming: validMealTiming,
        city: "",
        hour: selectedHour,
        minute: selectedMinute,
        days: undefined,
        language: "en",
        enabled: true,
      });
    } catch (err) {
      onToast(err instanceof Error ? err.message : "Could not save reminder.");
    }
  };

  const getMaxDragX = (): number => {
    const width = sliderTrackRef.current?.clientWidth ?? 0;
    return Math.max(0, width - KNOB_SIZE - TRACK_PAD * 2);
  };

  const triggerSlideComplete = (maxDragX: number) => {
    const validated = validateFields();
    if (!validated) {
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
      commitItem(validated.trimmedTitle, validated.trimmedNote);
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
          {pageTitle}
        </h1>
      </header>

      <main className="mx-auto w-full max-w-3xl flex-1 px-5 pt-3 pb-10 md:px-8">
        <form onSubmit={handleSubmit} className="space-y-5">
          {!isHydration && (
            <div>
              <label
                htmlFor="full-auto-title"
                className="block text-[14px] font-bold text-black"
              >
                {nameLabel}
              </label>
              <input
                id="full-auto-title"
                type="text"
                value={titleInput}
                onChange={(e) => {
                  const nextValue = e.target.value;
                  setTitleInput(nextValue);
                  if (isTablets && (nextValue.match(/\p{L}/gu) || []).length >= 4) {
                    setFieldErrors((prev) => ({ ...prev, title: false }));
                  }
                  if (isAutoReminder) {
                    const validTitle = (nextValue.match(/\p{L}/gu) || []).length >= 4;
                    setFieldErrors((prev) => ({ ...prev, title: !validTitle }));
                  }
                }}
                placeholder={namePlaceholder}
                className={`mt-1.5 min-h-[52px] w-full rounded-xl border-[1.5px] ${(isTablets || isAutoReminder) && fieldErrors.title ? "border-[#C62828] focus:border-[#C62828]" : "border-black focus:border-black"} bg-transparent px-3.5 text-[15px] text-black placeholder:text-black/55 focus:outline-none` }
              />
              {isTablets && fieldErrors.title && <p role="alert" className="mt-1.5 text-[12px] font-semibold text-[#C62828]">Invalid tablet name.</p>}
              {isAutoReminder && fieldErrors.title && <p role="alert" className="mt-1.5 text-[12px] font-semibold text-[#C62828]">Reminder title minimum four letters.</p>}
            </div>
          )}

          {!isTablets && <div>
            <label
              htmlFor="full-auto-note"
              className="block text-[14px] font-bold text-black"
            >
              {noteLabel}
            </label>
            {isHydration ? (
              <WaterQuantityField
                id="full-auto-note"
                value={noteInput}
                onChange={setNoteInput}
              />
            ) : (
              <textarea
                id="full-auto-note"
                rows={3}
                value={noteInput}
                onChange={(e) => {
                  const nextValue = e.target.value;
                  setNoteInput(nextValue);
                  if (isAutoReminder) {
                    const validDescription = (nextValue.match(/\p{L}/gu) || []).length >= 9;
                    setFieldErrors((prev) => ({ ...prev, description: !validDescription }));
                  }
                }}
                placeholder={notePlaceholder}
                className={`mt-1.5 min-h-[104px] w-full resize-y rounded-xl border-[1.5px] ${isAutoReminder && fieldErrors.description ? "border-[#C62828] focus:border-[#C62828]" : "border-black focus:border-black"} bg-transparent p-3.5 text-[15px] text-black placeholder:text-black/55 focus:outline-none` }
              />
            )}
            {isAutoReminder && fieldErrors.description && <p role="alert" className="mt-1.5 text-[12px] font-semibold text-[#C62828]">What you remind minimum nine letters.</p>}
          </div>}

          <TimePickerField
            label="Time"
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

          {isTablets && hasSelectedTime && mealOptions && mealOptions.length > 0 && (
            <div>
              <span className="block text-[14px] font-bold text-black">
                Meal Timing
              </span>
              <div className="mt-1.5 grid grid-cols-2 gap-3">
                {mealOptions.map((option) => {
                  const selected = mealTiming === option;
                  return (
                    <button
                      key={option}
                      type="button"
                      aria-pressed={selected}
                      onClick={() =>
                        setMealTiming((prev) => (prev === option ? "" : option))
                      }
                      className={`min-h-[48px] rounded-[14px] border-[1.5px] border-black px-3 text-sm font-semibold whitespace-nowrap transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-black ${
                        selected
                          ? "bg-black text-[#FADFB6]"
                          : "bg-transparent text-black hover:bg-black/5"
                      }`}
                    >
                      {option}
                    </button>
                  );
                })}
              </div>
            </div>
          )}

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
                    ? "Reminder updated"
                    : "Reminder added"}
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

          {item && (
            <SwipeDeleteButton
              label="Delete Reminder"
              onDeleteComplete={() => {
                onDelete(item.id);
                onToast("Reminder deleted.");
              }}
            />
          )}
        </form>
      </main>
    </div>
  );
}
