import { useState } from "react";
import { CalendarDays, ChevronLeft, ChevronRight } from "lucide-react";
import type { TodoItem } from "../types/reminder";
import { TodoTaskCard, type TodoCardStatus } from "./TodoTaskCard";

interface TodoCalendarViewProps {
  todos: TodoItem[];
  onBack: () => void;
}

const WEEKDAYS = ["Su", "Mo", "Tu", "We", "Th", "Fr", "Sa"];

function toDateKey(date: Date): string {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, "0");
  const d = String(date.getDate()).padStart(2, "0");
  return `${y}-${m}-${d}`;
}

export function TodoCalendarView({ todos, onBack }: TodoCalendarViewProps) {
  const today = new Date();
  const [selectedDateKey, setSelectedDateKey] = useState<string>(() =>
    toDateKey(today)
  );
  const [calYear, setCalYear] = useState(() => today.getFullYear());
  const [calMonth, setCalMonth] = useState(() => today.getMonth());

  const tasksByDate = new Map<string, TodoItem[]>();
  for (const item of todos) {
    if (item.dueAt === undefined) continue;
    const key = toDateKey(new Date(item.dueAt));
    const list = tasksByDate.get(key);
    if (list) {
      list.push(item);
    } else {
      tasksByDate.set(key, [item]);
    }
  }

  const selectedTasks = tasksByDate.get(selectedDateKey) ?? [];
  const daysInMonth = new Date(calYear, calMonth + 1, 0).getDate();
  const firstWeekday = new Date(calYear, calMonth, 1).getDay();
  const monthLabel = new Intl.DateTimeFormat("en-US", {
    month: "long",
    year: "numeric",
  }).format(new Date(calYear, calMonth, 1));

  const startOfToday = new Date(
    today.getFullYear(),
    today.getMonth(),
    today.getDate()
  ).getTime();

  return (
    <div className="black-universe-dust-bg relative -top-2 flex min-h-[calc(100vh+8px)] flex-col overflow-hidden bg-black text-white" >
      <header className="mx-auto flex w-full max-w-3xl items-center justify-between gap-3 pl-1 pr-5 pt-6 pb-1 md:pl-2 md:pr-8">
        <div className="flex min-w-0 items-center gap-1">
          <button
            type="button"
            onClick={onBack}
            aria-label="Back"
            className="flex h-11 w-11 shrink-0 items-center justify-center rounded-xl text-white transition-colors hover:bg-[#1C1C1E] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#0A84FF]"
          >
            <ChevronLeft className="h-7 w-7" />
          </button>
          <div className="min-w-0">
            <h1 className="truncate text-[27px] font-bold tracking-tight text-white">
              To-do Calendar
            </h1>
          </div>
        </div>
      </header>

      <main className="mx-auto flex w-full max-w-3xl flex-1 flex-col px-5 pt-0 pb-10 md:px-8">
        <section aria-label="Calendar" className="relative isolate overflow-hidden rounded-[30px] border border-white/15 px-3 pt-4 pb-5 shadow-[inset_0_1px_1px_rgba(255,255,255,0.16),0_18px_55px_rgba(0,0,0,0.55)]" style={{ backgroundImage: "radial-gradient(ellipse at 48% 0%, rgba(220,222,226,0.42) 0%, rgba(125,127,132,0.28) 26%, rgba(24,25,28,0.92) 62%, rgba(82,84,90,0.76) 100%), linear-gradient(135deg, #343539 0%, #09090a 48%, #292a2e 100%)" }}>
          <div className="flex items-center justify-center gap-1 pb-3">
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
              className="flex h-9 w-9 items-center justify-center rounded-full border border-white/10 bg-black/25 text-white/90 shadow-[inset_0_1px_3px_rgba(255,255,255,0.12)] transition-colors hover:bg-white/10"
            >
              <ChevronLeft className="h-5 w-5" />
            </button>
            <span className="min-w-[142px] text-center text-base font-bold text-white">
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
              className="flex h-9 w-9 items-center justify-center rounded-full border border-white/10 bg-black/25 text-white/90 shadow-[inset_0_1px_3px_rgba(255,255,255,0.12)] transition-colors hover:bg-white/10"
            >
              <ChevronRight className="h-5 w-5" />
            </button>
          </div>

          <div className="grid grid-cols-7 gap-1 text-center text-xs font-bold tracking-wide text-white/75">
            {WEEKDAYS.map((wd) => (
              <div key={wd} className="py-2">
                {wd}
              </div>
            ))}
          </div>

          <div className="mt-1 grid grid-cols-7 gap-1 text-center">
            {Array.from({ length: firstWeekday }).map((_, i) => (
              <div key={`empty-${i}`} className="h-11" />
            ))}
            {Array.from({ length: daysInMonth }, (_, i) => i + 1).map(
              (dayNum) => {
                const candidate = `${calYear}-${String(calMonth + 1).padStart(
                  2,
                  "0"
                )}-${String(dayNum).padStart(2, "0")}`;
                const isSelected = candidate === selectedDateKey;
                const taskCount = tasksByDate.get(candidate)?.length ?? 0;

                return (
                  <button
                    key={dayNum}
                    type="button"
                    onClick={() => setSelectedDateKey(candidate)}
                    className={`font-mono-tabular relative mx-auto flex h-11 w-11 flex-col items-center justify-center rounded-full border text-sm font-semibold transition-all ${
                      isSelected
                        ? "border-[#9ce9df]/70 bg-[#83d9ce] text-[#10201e] shadow-[0_0_22px_rgba(131,217,206,0.28),inset_0_1px_2px_rgba(255,255,255,0.55)]"
                        : "border-white/[0.035] bg-[#292a2f]/90 text-white/90 shadow-[inset_0_1px_2px_rgba(255,255,255,0.045)] hover:bg-[#3a3b40]"
                    }`}
                  >
                    <span>{dayNum}</span>
                    {taskCount > 0 && (
                      <span
                        className={`mt-0.5 text-[10px] font-bold leading-none ${
                          isSelected ? "text-white/95" : "text-[#0A84FF]"
                        }`}
                      >
                        {taskCount}
                      </span>
                    )}
                  </button>
                );
              }
            )}
          </div>
        </section>

        <section
          aria-label="Tasks on selected date"
          className="mt-4 flex flex-1 flex-col"
        >
          {selectedTasks.length === 0 ? (
            <div className="flex flex-1 flex-col items-center justify-center py-12 text-center">
              <div className="flex h-12 w-12 items-center justify-center rounded-full border border-[#38383A] bg-[#1C1C1E] text-[#8E8E93]">
                <CalendarDays className="h-5 w-5" />
              </div>
              <p className="mt-3 text-base font-bold text-white">
                No tasks on this day
              </p>
            </div>
          ) : (
            <ul className="space-y-3.5">
              {selectedTasks.map((item, index) => {
                const status: TodoCardStatus = item.completed
                  ? "Completed"
                  : (item.dueAt ?? item.createdAt) < startOfToday
                    ? "Missed"
                    : "Pending";
                return (
                  <TodoTaskCard
                    key={item.id}
                    item={item}
                    index={index}
                    status={status}
                  />
                );
              })}
            </ul>
          )}
        </section>
      </main>
    </div>
  );
}
