import { useMemo, useState } from "react";
import { CalendarDays, ChevronLeft, ChevronRight } from "lucide-react";
import type { AutomationItem, ReminderItem } from "../types/reminder";
import { BrushStrokeRow } from "./BrushStrokeRow";

interface RemindersCalendarViewProps {
  reminders: ReminderItem[];
  automations: AutomationItem[];
  onBack: () => void;
}

type CalendarEntry = {
  id: string;
  title: string;
  time: string;
  kind: string;
  enabled: boolean;
  topRightLabel: string;
};

const WEEKDAYS = ["Su", "Mo", "Tu", "We", "Th", "Fr", "Sa"];

function dateKey(date: Date): string {
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, "0")}-${String(date.getDate()).padStart(2, "0")}`;
}

function timeLabel(hour: number, minute: number): string {
  const d = new Date();
  d.setHours(hour, minute, 0, 0);
  return new Intl.DateTimeFormat("en-US", { hour: "numeric", minute: "2-digit", hour12: true }).format(d);
}

function occursOnAutomation(item: AutomationItem, date: Date): boolean {
  const start = new Date(item.startAt ?? 0);
  start.setHours(0, 0, 0, 0);
  const day = new Date(date);
  day.setHours(0, 0, 0, 0);
  // Automations are daily recurring reminders: show them on every calendar
  // date from their saved start date until the user deletes them.
  return day.getTime() >= start.getTime();
}

function occursOnReminder(item: ReminderItem, date: Date): boolean {
  const occurrenceStart = new Date(item.startAt ?? item.timeMillis);
  occurrenceStart.setHours(0, 0, 0, 0);
  const day = new Date(date);
  day.setHours(0, 0, 0, 0);
  if (day.getTime() < occurrenceStart.getTime()) return false;
  if (item.repeat === "Daily") return true;
  if (item.repeat === "Weekly") return day.getDay() === new Date(item.startAt ?? item.timeMillis).getDay();
  return dateKey(new Date(item.timeMillis)) === dateKey(date);
}

export function RemindersCalendarView({ reminders, automations, onBack }: RemindersCalendarViewProps) {
  const today = new Date();
  const [selectedDateKey, setSelectedDateKey] = useState(() => dateKey(today));
  const [calYear, setCalYear] = useState(() => today.getFullYear());
  const [calMonth, setCalMonth] = useState(() => today.getMonth());

  const entriesByDate = useMemo(() => {
    const map = new Map<string, CalendarEntry[]>();
    const add = (key: string, entry: CalendarEntry) => {
      const list = map.get(key) ?? [];
      list.push(entry);
      map.set(key, list);
    };
    const daysInMonth = new Date(calYear, calMonth + 1, 0).getDate();
    for (let dayNum = 1; dayNum <= daysInMonth; dayNum++) {
      const date = new Date(calYear, calMonth, dayNum);
      const key = dateKey(date);
      for (const item of reminders) {
        if (!occursOnReminder(item, date)) continue;
        const when = new Date(item.timeMillis);
        add(key, {
          id: item.id,
          title: item.title,
          time: timeLabel(when.getHours(), when.getMinutes()),
          kind: "Normal reminder",
          enabled: item.enabled,
          topRightLabel: item.completedOccurrenceAt && dateKey(new Date(item.completedOccurrenceAt)) === key
            ? "Completed"
            : (() => {
                const occurrenceTime = new Date(date);
                occurrenceTime.setHours(when.getHours(), when.getMinutes(), 0, 0);
                return occurrenceTime.getTime() < Date.now() ? "Missed" : "Pending";
              })(),
        });
      }
      for (const item of automations) {
        if (!occursOnAutomation(item, date)) continue;
        const kind = item.type === "WEATHER"
          ? "Weather"
          : item.category === "tablets"
            ? "Tablet"
            : item.category === "hydration"
              ? "Hydration"
              : "Auto reminder";
        add(key, {
          id: item.id,
          title: item.title,
          time: timeLabel(item.hour, item.minute),
          kind,
          enabled: item.enabled,
          topRightLabel: "Every day",
        });
      }
    }
    for (const list of map.values()) list.sort((a, b) => a.time.localeCompare(b.time));
    return map;
  }, [reminders, automations, calYear, calMonth]);

  const selectedEntries = entriesByDate.get(selectedDateKey) ?? [];
  const daysInMonth = new Date(calYear, calMonth + 1, 0).getDate();
  const firstWeekday = new Date(calYear, calMonth, 1).getDay();
  const monthLabel = new Intl.DateTimeFormat("en-US", { month: "long", year: "numeric" }).format(new Date(calYear, calMonth, 1));

  return (
    <div className="black-universe-dust-bg relative -top-2 flex min-h-[calc(100vh+8px)] flex-col overflow-hidden bg-black text-white" >
      <header className="mx-auto flex w-full max-w-3xl items-center justify-between gap-3 pl-1 pr-5 pt-6 pb-1 md:pl-2 md:pr-8">
        <div className="flex min-w-0 items-center gap-1">
          <button type="button" onClick={onBack} aria-label="Back" className="flex h-11 w-11 shrink-0 items-center justify-center rounded-xl text-white transition-colors hover:bg-white/10">
            <ChevronLeft className="h-7 w-7" />
          </button>
          <h1 className="truncate text-[27px] font-bold tracking-tight text-white">Remindo Calendar</h1>
        </div>
      </header>

      <main className="mx-auto flex w-full max-w-3xl flex-1 flex-col px-5 pt-2 pb-10 md:px-8">
        <section aria-label="Calendar" className="relative isolate overflow-hidden rounded-[30px] border border-white/15 px-3 pt-4 pb-5 shadow-[inset_0_1px_1px_rgba(255,255,255,0.16),0_18px_55px_rgba(0,0,0,0.55)]" style={{ backgroundImage: "radial-gradient(ellipse at 48% 0%, rgba(220,222,226,0.42) 0%, rgba(125,127,132,0.28) 26%, rgba(24,25,28,0.92) 62%, rgba(82,84,90,0.76) 100%), linear-gradient(135deg, #343539 0%, #09090a 48%, #292a2e 100%)" }}>
          <div className="flex items-center justify-center gap-1 pb-3">
            <button type="button" aria-label="Previous month" onClick={() => {
              if (calMonth === 0) { setCalMonth(11); setCalYear(y => y - 1); }
              else setCalMonth(m => m - 1);
            }} className="flex h-9 w-9 items-center justify-center rounded-full border border-white/10 bg-black/25 text-white/90 shadow-[inset_0_1px_3px_rgba(255,255,255,0.12)] transition-colors hover:bg-white/10">
              <ChevronLeft className="h-5 w-5" />
            </button>
            <span className="min-w-[142px] text-center text-base font-bold text-white">{monthLabel}</span>
            <button type="button" aria-label="Next month" onClick={() => {
              if (calMonth === 11) { setCalMonth(0); setCalYear(y => y + 1); }
              else setCalMonth(m => m + 1);
            }} className="flex h-9 w-9 items-center justify-center rounded-full border border-white/10 bg-black/25 text-white/90 shadow-[inset_0_1px_3px_rgba(255,255,255,0.12)] transition-colors hover:bg-white/10">
              <ChevronRight className="h-5 w-5" />
            </button>
          </div>

          <div className="grid grid-cols-7 gap-1 text-center text-xs font-bold tracking-wide text-white/75">
            {WEEKDAYS.map(wd => <div key={wd} className="py-2">{wd}</div>)}
          </div>
          <div className="mt-1 grid grid-cols-7 gap-1 text-center">
            {Array.from({ length: firstWeekday }).map((_, i) => <div key={`empty-${i}`} className="h-11" />)}
            {Array.from({ length: daysInMonth }, (_, i) => i + 1).map(dayNum => {
              const key = dateKey(new Date(calYear, calMonth, dayNum));
              const selected = key === selectedDateKey;
              const count = entriesByDate.get(key)?.length ?? 0;
              return (
                <button key={key} type="button" onClick={() => setSelectedDateKey(key)}
                  className={`font-mono-tabular relative mx-auto flex h-11 w-11 flex-col items-center justify-center rounded-full border text-sm font-semibold transition-all ${selected ? "border-[#9ce9df]/70 bg-[#83d9ce] text-[#10201e] shadow-[0_0_22px_rgba(131,217,206,0.28),inset_0_1px_2px_rgba(255,255,255,0.55)]" : "border-white/[0.035] bg-[#292a2f]/90 text-white/90 shadow-[inset_0_1px_2px_rgba(255,255,255,0.045)] hover:bg-[#3a3b40]"}`}>
                  <span>{dayNum}</span>
                  {count > 0 && <span className={`mt-0.5 text-[10px] font-bold leading-none ${selected ? "text-white/95" : "text-[#b9c4ff]"}`}>{count}</span>}
                </button>
              );
            })}
          </div>
        </section>

        <section aria-label="Reminders on selected date" className="mt-4 flex flex-1 flex-col">
          {selectedEntries.length === 0 ? (
            <div className="flex flex-1 flex-col items-center justify-center py-12 text-center">
              <div className="flex h-12 w-12 items-center justify-center rounded-full border border-white/15 bg-white/[0.07] text-white/70 shadow-[inset_0_1px_3px_rgba(255,255,255,0.12)]">
                <CalendarDays className="h-5 w-5" />
              </div>
              <p className="mt-3 text-base font-bold text-white">No reminders on this day</p>
            </div>
          ) : (
            <ul className="space-y-3">
              {selectedEntries.map((entry, index) => (
                <li key={`${entry.id}-${index}`} className={entry.enabled ? undefined : "opacity-55"}>
                  <BrushStrokeRow
                    index={index}
                    title={entry.title}
                    subtitle={`${entry.enabled ? "" : "Paused · "}${entry.time}`}
                    topRightLabel={entry.topRightLabel}
                    stackRightMeta
                    showSerialNumber={false}
                  />
                </li>
              ))}
            </ul>
          )}
        </section>
      </main>
    </div>
  );
}
