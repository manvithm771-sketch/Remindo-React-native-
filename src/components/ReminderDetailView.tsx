import { ChevronLeft } from "lucide-react";
import type { ReminderItem } from "../types/reminder";
import { BrushStrokeRow } from "./BrushStrokeRow";
import { SwipeRightButton } from "./SwipeRightButton";
import { SwipeDeleteButton } from "./SwipeDeleteButton";

interface ReminderDetailViewProps {
  item: ReminderItem;
  index: number;
  onBack: () => void;
  onEdit: (item: ReminderItem) => void;
  onDelete: (id: string) => void;
}

function formatDate(timeMillis: number): string {
  const d = new Date(timeMillis);
  const weekday = new Intl.DateTimeFormat("en-US", { weekday: "short" }).format(d);
  const month = new Intl.DateTimeFormat("en-US", { month: "short" }).format(d);
  const day = d.getDate();
  const year = d.getFullYear();
  return `${weekday}, ${month} ${day} ${year}`;
}

function formatTime(timeMillis: number): string {
  return new Intl.DateTimeFormat("en-US", {
    hour: "numeric",
    minute: "2-digit",
    hour12: true,
  }).format(new Date(timeMillis));
}

export function ReminderDetailView({
  item,
  index,
  onBack,
  onEdit,
  onDelete,
}: ReminderDetailViewProps) {
  return (
    <div className="automation-paper-bg flex min-h-screen flex-col">
      <header className="mx-auto flex w-full max-w-3xl items-center gap-1 pl-1 pr-5 pt-6 pb-3 md:pl-2 md:pr-8">
        <button
          type="button"
          onClick={onBack}
          aria-label="Back"
          className="flex h-11 w-11 items-center justify-center rounded-xl text-[#19191D] transition-colors hover:bg-black/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#3478F6]"
        >
          <ChevronLeft className="h-7 w-7" />
        </button>
        <h1 className="text-[27px] font-bold tracking-tight text-[#19191D]">
          Reminder details
        </h1>
      </header>

      <main className="mx-auto w-full max-w-3xl flex-1 space-y-5 px-5 pt-3 pb-10 md:px-8">
        <BrushStrokeRow
          index={index}
          title={item.title}
          subtitle={formatTime(item.timeMillis)}
        />

        <div className="permission-reference-card permission-card-green reminder-detail-green-card space-y-4">
          <div>
            <p className="text-[12px] font-bold tracking-wide text-[#B7DDBB]">
              REMIND
            </p>
            <p className="mt-1.5 text-[16px] leading-relaxed text-[#EEE9D8]">
              {item.description || "No description added."}
            </p>
          </div>

          <div className="h-px bg-[#B7DDBB]/30" />

          <div className="grid grid-cols-2 gap-4">
            <div>
              <p className="text-[12px] font-bold tracking-wide text-[#B7DDBB]">
                DATE
              </p>
              <p className="font-mono-tabular mt-1 text-[15px] font-medium text-[#EEE9D8]">
                {formatDate(item.timeMillis)}
              </p>
            </div>

            <div>
              <p className="text-[12px] font-bold tracking-wide text-[#B7DDBB]">
                TIME
              </p>
              <p className="font-mono-tabular mt-1 text-[15px] font-medium text-[#EEE9D8]">
                {formatTime(item.timeMillis)}
              </p>
            </div>
          </div>
        </div>

        <div className="space-y-3">
          <SwipeRightButton
            label="Edit Reminder"
            activeLabel="Opening..."
            doneLabel="Opening..."
            delayMs={150}
            hapticOnComplete={false}
            onComplete={() => onEdit(item)}
          />

          <SwipeDeleteButton
            label="Delete Reminder"
            onDeleteComplete={() => onDelete(item.id)}
          />
        </div>
      </main>
    </div>
  );
}
