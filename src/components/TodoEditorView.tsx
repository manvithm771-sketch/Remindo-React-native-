import { useState } from "react";
import { ChevronLeft, ChevronRight } from "lucide-react";
import { SwipeRightButton } from "./SwipeRightButton";
import { TimePickerField } from "./TimePickerField";

interface TodoEditorViewProps {
  onBack: () => void;
  onSave: (title: string, dueAt: number, hasTime: boolean) => void;
  onToast: (message: string) => void;
}

const WEEKDAYS = ["Su", "Mo", "Tu", "We", "Th", "Fr", "Sa"];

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

export function TodoEditorView({
  onBack,
  onSave,
  onToast,
}: TodoEditorViewProps) {
  const now = new Date();

  const [title, setTitle] = useState("");
  const [dateStr, setDateStr] = useState("");
  const [timeStr, setTimeStr] = useState("");
  const [dateError, setDateError] = useState("");

  const [calendarOpen, setCalendarOpen] = useState(false);
  const [calYear, setCalYear] = useState(() => now.getFullYear());
  const [calMonth, setCalMonth] = useState(() => now.getMonth());

  const openCalendar = () => {
    if (dateStr) {
      const [y, m] = dateStr.split("-").map(Number);
      setCalYear(y || now.getFullYear());
      setCalMonth((m || 1) - 1);
    } else {
      const current = new Date();
      setCalYear(current.getFullYear());
      setCalMonth(current.getMonth());
    }
    setCalendarOpen(true);
  };

  const validateTask = (): boolean => {
    if (!title.trim()) {
      onToast("Enter a task first.");
      return false;
    }
    if (!dateStr) {
      setDateError("Please select a date.");
      onToast("Please select a date.");
      return false;
    }
    return true;
  };

  const handleAddTask = () => {
    if (!validateTask()) return;
    const trimmed = title.trim();
    const [year, month, day] = dateStr.split("-").map(Number);
    const [hours, minutes] = timeStr ? timeStr.split(":").map(Number) : [12, 0];
    const dueAt = new Date(
      year || now.getFullYear(),
      (month || now.getMonth() + 1) - 1,
      day || now.getDate(),
      hours,
      minutes,
      0,
      0
    ).getTime();
    onSave(trimmed, dueAt, Boolean(timeStr));
  };

  const daysInMonth = new Date(calYear, calMonth + 1, 0).getDate();
  const firstWeekday = new Date(calYear, calMonth, 1).getDay();
  const monthLabel = new Intl.DateTimeFormat("en-US", {
    month: "long",
    year: "numeric",
  }).format(new Date(calYear, calMonth, 1));

  return (
    <div className="automation-sage-mist flex min-h-screen flex-col text-[#19191D]">
      <header className="mx-auto flex w-full max-w-3xl items-center gap-1 pl-1 pr-5 pt-6 pb-3 md:pl-2 md:pr-8">
        <button
          type="button"
          onClick={onBack}
          aria-label="Back"
          className="flex h-11 w-11 shrink-0 items-center justify-center rounded-xl text-[#19191D] transition-colors hover:bg-black/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-black"
        >
          <ChevronLeft className="h-7 w-7" />
        </button>
        <h1 className="text-[27px] font-bold tracking-tight text-[#19191D]">
          Add Task
        </h1>
      </header>

      <main className="mx-auto w-full max-w-3xl flex-1 px-5 pt-3 pb-10 md:px-8">
        <form onSubmit={(e) => e.preventDefault()} className="space-y-5">
          <div>
            <label
              htmlFor="todo-title-input"
              className="block text-[14px] font-bold text-[#19191D]"
            >
              Task
            </label>
            <textarea
              id="todo-title-input"
              rows={4}
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              placeholder="e.g. Buy groceries"
              autoFocus
              className="mt-1.5 min-h-[120px] w-full resize-y rounded-[14px] border-[1.5px] border-black bg-[#FEEBCC]/45 p-3.5 text-[15.5px] font-medium text-[#19191D] placeholder:text-black/50 focus:border-black focus:outline-none"
            />
          </div>

          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
            <div>
              <label className="block text-[14px] font-bold text-[#19191D]">
                Date
              </label>
              <button
                type="button"
                onClick={openCalendar}
                aria-label="Date"
                className="font-mono-tabular mt-1.5 flex min-h-[48px] w-full items-center rounded-[14px] border-[1.5px] border-black bg-[#FEEBCC]/45 px-3.5 text-left text-sm font-medium text-[#19191D] transition-colors hover:bg-[#FEEBCC]/70 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-black"
              >
                {dateStr ? formatDisplayDate(dateStr) : ""}
              </button>
              {dateError && (
                <p className="mt-1.5 text-xs font-semibold text-red-700">
                  {dateError}
                </p>
              )}
            </div>

            <TimePickerField
              label="Time"
              hour24={timeStr ? Number(timeStr.split(":")[0]) : now.getHours()}
              minute={timeStr ? Number(timeStr.split(":")[1]) : now.getMinutes()}
              selectedDate={dateStr || `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, "0")}-${String(now.getDate()).padStart(2, "0")}`}
              isEmpty={!timeStr}
              onChange={(hour, minute) => {
                setTimeStr(`${String(hour).padStart(2, "0")}:${String(minute).padStart(2, "0")}`);
              }}
            />
          </div>

          <SwipeRightButton
            label="Add Task"
            activeLabel="Adding..."
            doneLabel="Task added"
            trackColorClass="bg-[#F97316]"
            knobColorClass="text-[#F97316]"
            delayMs={1000}
            onBeforeComplete={validateTask}
            onComplete={handleAddTask}
          />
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
                        setDateError("");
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
