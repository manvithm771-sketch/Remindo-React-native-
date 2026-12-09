import { CalendarDays, Plus } from "lucide-react";
import type { ReminderItem } from "../types/reminder";
import { BrushStrokeRow } from "./BrushStrokeRow";
import { triggerTapHaptic } from "../services/soundEffects";

interface ReminderHomeViewProps {
  reminders: ReminderItem[];
  onAddReminder: () => void;
  onOpenCalendar?: () => void;
  onSelectReminder: (item: ReminderItem, index: number) => void;
}

function formatShortDateTime(timeMillis: number, enabled: boolean): string {
  const date = new Date(timeMillis);
  const weekday = new Intl.DateTimeFormat("en-US", { weekday: "short" }).format(date);
  const time = new Intl.DateTimeFormat("en-US", {
    hour: "numeric",
    minute: "2-digit",
    hour12: true,
  }).format(date);
  return enabled ? `${weekday}\n${time}` : `${weekday}\n${time}\nPaused`;
}

export function ReminderHomeView({
  reminders,
  onAddReminder,
  onOpenCalendar,
  onSelectReminder,
}: ReminderHomeViewProps) {
  const ordered = reminders.filter((item) => !item.hiddenFromHome).sort((a, b) => a.timeMillis - b.timeMillis);

  return (
    <div className="automation-paper-bg relative -top-8 flex min-h-[calc(100vh-80px)] flex-col">
      <header className="mx-auto flex w-full max-w-3xl items-center justify-between gap-4 px-5 pt-8 pb-3 md:px-8">
        <h1 className="flex items-center">
          <img
            src="./remindo-wordmark.png"
            alt="ReminDO"
            className="h-[34px] w-auto object-contain object-left"
          />
        </h1>
        <div className="flex shrink-0 items-center gap-2.5">
          {onOpenCalendar && (
            <button
              type="button"
              onClick={onOpenCalendar}
              aria-label="Reminders calendar"
              title="Reminders calendar"
              className="flex h-12 w-12 shrink-0 items-center justify-center rounded-full border-[1.5px] border-[#471700]/35 bg-[#FEEBCC] text-[#362013] shadow-xs transition-transform duration-150 hover:bg-[#FEEBCC]/85 active:scale-95 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#19191D]"
            >
              <CalendarDays className="h-5 w-5 stroke-[2.25]" />
            </button>
          )}
          <button
            type="button"
            onClick={() => { triggerTapHaptic(); onAddReminder(); }}
            aria-label="Add reminder"
            className="flex h-12 w-12 shrink-0 items-center justify-center rounded-full bg-[#B95B1F] text-white shadow-xs transition-transform duration-150 hover:opacity-95 active:scale-95 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#19191D]"
          >
            <Plus className="h-6 w-6 stroke-[2.5]" />
          </button>
        </div>
      </header>

      <main className="mx-auto flex w-full max-w-5xl flex-1 flex-col px-1.5 pt-3 pb-28 md:px-4">
        {ordered.length === 0 ? (
          <div className="flex flex-1 flex-col items-center justify-center py-20 text-center">
            <p className="text-lg font-bold text-[#19191D]">No Reminders</p>
          </div>
        ) : (
          <div className="mt-2 space-y-4">
            {ordered.map((item, index) => (
              <div
                key={item.id}
                className={item.enabled ? undefined : "opacity-60"}
              >
                <BrushStrokeRow
                  index={index}
                  title={item.title}
                  subtitle={formatShortDateTime(item.timeMillis, item.enabled)}
                  onClick={() => onSelectReminder(item, index)}
                />
              </div>
            ))}
          </div>
        )}
      </main>
    </div>
  );
}
