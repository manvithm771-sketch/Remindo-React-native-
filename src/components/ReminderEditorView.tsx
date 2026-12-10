import { useEffect, useRef, useState } from "react";
import { ArrowRight, Check, ChevronLeft, ChevronRight } from "lucide-react";
import { playWheelTickSound, warmUpAudio, triggerAddSuccessHaptic } from "../services/soundEffects";
import type { ReminderItem } from "../types/reminder";
import { TimePickerField } from "./TimePickerField";

interface ReminderEditorViewProps {
  item: ReminderItem | null;
  onBack: () => void;
  onSave: (item: ReminderItem) => void;
  onToast: (message: string) => void;
}

const WEEKDAYS = ["Su", "Mo", "Tu", "We", "Th", "Fr", "Sa"];

function toDateInputValue(date: Date): string {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, "0");
  const d = String(date.getDate()).padStart(2, "0");
  return `${y}-${m}-${d}`;
}

function toTimeInputValue(date: Date): string {
  const h = String(date.getHours()).padStart(2, "0");
  const min = String(date.getMinutes()).padStart(2, "0");
  return `${h}:${min}`;
}

function formatDisplayDate(dateStr: string): string {
  const [y, m, d] = dateStr.split("-").map(Number);
  const dt = new Date(y || 2026, (m || 1) - 1, d || 1);
  return new Intl.DateTimeFormat("en-US", {
    weekday: "short",
    day: "numeric",
    month: "short",
    year: "numeric",
  }).format(dt);
}

function generateId(): string {
  if (typeof crypto !== "undefined" && typeof crypto.randomUUID === "function") {
    return crypto.randomUUID();
  }
  return `${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
}

export function ReminderEditorView({
  item,
  onBack,
  onSave,
  onToast,
}: ReminderEditorViewProps) {
  const initialDate = new Date(item?.timeMillis ?? Date.now());

  const [title, setTitle] = useState(item?.title ?? "");
  const [description, setDescription] = useState(item?.description ?? "");
  const [fieldErrors, setFieldErrors] = useState({ title: false, description: false });
  const [dateStr, setDateStr] = useState(() =>
    item ? toDateInputValue(new Date(item.timeMillis)) : ""
  );
  const [timeStr, setTimeStr] = useState(() =>
    item ? toTimeInputValue(new Date(item.timeMillis)) : ""
  );

  const [calendarOpen, setCalendarOpen] = useState(false);
  const [calYear, setCalYear] = useState(() => initialDate.getFullYear());
  const [calMonth, setCalMonth] = useState(() => initialDate.getMonth());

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

  const openCalendar = () => {
    if (dateStr) {
      const [y, m] = dateStr.split("-").map(Number);
      setCalYear(y || initialDate.getFullYear());
      setCalMonth((m || 1) - 1);
    } else {
      const today = new Date();
      setCalYear(today.getFullYear());
      setCalMonth(today.getMonth());
    }
    setCalendarOpen(true);
  };

  const [parsedHourRaw, parsedMinRaw] = timeStr
    ? timeStr.split(":").map(Number)
    : [NaN, NaN];
  const currentHour24 = Number.isFinite(parsedHourRaw)
    ? parsedHourRaw
    : new Date().getHours();
  const currentMinute = Number.isFinite(parsedMinRaw)
    ? parsedMinRaw
    : new Date().getMinutes();

  const validateFields = (): {
    trimmedTitle: string;
    trimmedDescription: string;
  } | null => {
    const trimmedTitle = title.trim();
    const titleLetterCount = (trimmedTitle.match(/\p{L}/gu) || []).length;
    const trimmedDescription = description.trim();
    const descriptionLetterCount = (trimmedDescription.match(/\p{L}/gu) || []).length;
    const nextFieldErrors = { title: titleLetterCount < 4, description: descriptionLetterCount < 9 };
    setFieldErrors(nextFieldErrors);
    if (nextFieldErrors.title || nextFieldErrors.description) return null;
    if (!dateStr) {
      onToast("Please select a date.");
      return null;
    }
    if (!timeStr) {
      onToast("Please select a time.");
      return null;
    }
    const [selectedYear, selectedMonth, selectedDay] = dateStr.split("-").map(Number);
    const [selectedHour, selectedMinute] = timeStr.split(":").map(Number);
    const scheduled = new Date(selectedYear, selectedMonth - 1, selectedDay, selectedHour, selectedMinute, 0, 0);
    const now = new Date();
    const minimum = new Date(now);
    minimum.setSeconds(0, 0);
    minimum.setMinutes(minimum.getMinutes() + 1);
    if (scheduled.getTime() < minimum.getTime()) {
      onToast("Choose a time in the next minute or later.");
      return null;
    }
    return { trimmedTitle, trimmedDescription };
  };

  const commitReminder = (
    trimmedTitle: string,
    trimmedDescription: string
  ) => {
    const [year, month, day] = dateStr.split("-").map(Number);
    const [hours, minutes] = timeStr.split(":").map(Number);
    const scheduled = new Date(
      year || initialDate.getFullYear(),
      (month || initialDate.getMonth() + 1) - 1,
      day || initialDate.getDate(),
      hours ?? 8,
      minutes ?? 0,
      0,
      0
    );

    onSave({
      id: item?.id ?? generateId(),
      title: trimmedTitle,
      description: trimmedDescription,
      timeMillis: scheduled.getTime(),
      language: "en",
      repeat: item?.repeat ?? "None",
      enabled: true,
    });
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
      commitReminder(validated.trimmedTitle, validated.trimmedDescription);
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

  const daysInMonth = new Date(calYear, calMonth + 1, 0).getDate();
  const firstWeekday = new Date(calYear, calMonth, 1).getDay();
  const monthLabel = new Intl.DateTimeFormat("en-US", {
    month: "long",
    year: "numeric",
  }).format(new Date(calYear, calMonth, 1));

  return (
    <div className="automation-sage-mist flex min-h-screen flex-col pt-3">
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
          {item ? "Edit Reminder" : "Add Reminder"}
        </h1>
      </header>

      <main className="mx-auto w-full max-w-3xl flex-1 px-5 pt-3 pb-10 md:px-8">
        <form onSubmit={handleSubmit} className="space-y-5">
          <div>
            <label
              htmlFor="reminder-title"
              className="block text-[14px] font-bold text-black"
            >
              Reminder Name
            </label>
            <input
              id="reminder-title"
              type="text"
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              placeholder="e.g. Electricity bill"
              className={`mt-1.5 min-h-[52px] w-full rounded-xl border-[1.5px] ${fieldErrors.title ? "border-[#C62828]" : "border-black"} bg-transparent px-3.5 text-[15px] text-black placeholder:text-black/55 focus:border-black focus:outline-none`}
            />
            {fieldErrors.title && <p role="alert" className="mt-1.5 text-[12px] font-semibold text-[#C62828]">Reminder title minimum four letters.</p>}
          </div>

          <div>
            <label
              htmlFor="reminder-description"
              className="block text-[14px] font-bold text-black"
            >
              What Remind you
            </label>
            <textarea
              id="reminder-description"
              rows={3}
              value={description}
              onChange={(e) => setDescription(e.target.value)}
              placeholder="Write what you want to be reminded about"
              className={`mt-1.5 min-h-[104px] w-full resize-y rounded-xl border-[1.5px] ${fieldErrors.description ? "border-[#C62828]" : "border-black"} bg-transparent p-3.5 text-[15px] text-black placeholder:text-black/55 focus:border-black focus:outline-none`}
            />
            {fieldErrors.description && <p role="alert" className="mt-1.5 text-[12px] font-semibold text-[#C62828]">What you remind minimum nine letters.</p>}
          </div>

          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
            <div>
              <label className="block text-[14px] font-bold text-black">
                Date
              </label>
              <button
                type="button"
                onClick={openCalendar}
                aria-label="Date"
                className="font-mono-tabular mt-1.5 flex min-h-[48px] w-full items-center rounded-[14px] border-[1.5px] border-black bg-transparent px-3.5 text-left text-sm font-medium text-black transition-colors hover:bg-black/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-black"
              >
                {dateStr ? formatDisplayDate(dateStr) : ""}
              </button>
            </div>

            <TimePickerField
              label="Time"
              hour24={currentHour24}
              minute={currentMinute}
              selectedDate={dateStr || toDateInputValue(new Date())}
              isEmpty={!timeStr}
              onChange={(nextH, nextM) => {
                setTimeStr(
                  `${String(nextH).padStart(2, "0")}:${String(nextM).padStart(2, "0")}`
                );
              }}
            />
          </div>

          <div
            ref={sliderTrackRef}
            aria-label={item ? "Swipe to Edit Reminder" : "Swipe to Add Reminder"}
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
                ? item
                  ? "Edit Reminder"
                  : "Add Reminder"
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
              aria-label={
                item
                  ? "Swipe right to edit reminder"
                  : "Swipe right to add reminder"
              }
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
        </form>
      </main>

      {calendarOpen && (
        <div
          role="dialog"
          aria-modal="true"
          aria-label="Choose date"
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/50 p-4 backdrop-blur-xs"
        >
          <div className="w-full max-w-sm rounded-[22px] border-[1.5px] border-black bg-[#FADFB6] p-5 shadow-xl">
            <div className="flex items-center justify-between pb-3">
              <button
                type="button"
                aria-label="Previous month"
                onClick={() => {
                  if (calMonth === 0) {
                    setCalMonth(11);
                    setCalYear((y) => y - 1);
                  } else {
                    setCalMonth((m) => m - 1);
                  }
                }}
                className="flex h-9 w-9 items-center justify-center rounded-lg border border-black/40 text-black hover:bg-black/5"
              >
                <ChevronLeft className="h-5 w-5" />
              </button>
              <span className="text-base font-bold text-black">
                {monthLabel}
              </span>
              <button
                type="button"
                aria-label="Next month"
                onClick={() => {
                  if (calMonth === 11) {
                    setCalMonth(0);
                    setCalYear((y) => y + 1);
                  } else {
                    setCalMonth((m) => m + 1);
                  }
                }}
                className="flex h-9 w-9 items-center justify-center rounded-lg border border-black/40 text-black hover:bg-black/5"
              >
                <ChevronRight className="h-5 w-5" />
              </button>
            </div>

            <div className="grid grid-cols-7 gap-1 text-center text-xs font-bold text-black/70">
              {WEEKDAYS.map((wd) => (
                <div key={wd} className="py-1">
                  {wd}
                </div>
              ))}
            </div>

            <div className="mt-1 grid grid-cols-7 gap-1 text-center">
              {Array.from({ length: firstWeekday }).map((_, i) => (
                <div key={`empty-${i}`} className="h-9" />
              ))}
              {Array.from({ length: daysInMonth }, (_, i) => i + 1).map(
                (dayNum) => {
                  const candidate = `${calYear}-${String(calMonth + 1).padStart(
                    2,
                    "0"
                  )}-${String(dayNum).padStart(2, "0")}`;
                  const isSelected = candidate === dateStr;
                  return (
                    <button
                      key={dayNum}
                      type="button"
                      onClick={() => {
                        setDateStr(candidate);
                        setCalendarOpen(false);
                      }}
                      className={`font-mono-tabular flex h-9 items-center justify-center rounded-lg text-sm font-semibold transition-colors ${
                        isSelected
                          ? "bg-black text-[#FADFB6]"
                          : "text-black hover:bg-black/10"
                      }`}
                    >
                      {dayNum}
                    </button>
                  );
                }
              )}
            </div>

            <button
              type="button"
              onClick={() => setCalendarOpen(false)}
              className="mt-4 min-h-[42px] w-full rounded-xl border-[1.5px] border-black text-sm font-semibold text-black hover:bg-black/5"
            >
              Cancel
            </button>
          </div>
        </div>
      )}

    </div>
  );
}
