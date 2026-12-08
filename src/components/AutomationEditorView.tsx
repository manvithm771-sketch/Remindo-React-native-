import { useMemo } from "react";
import { ChevronLeft, Plus } from "lucide-react";
import { formatAutomationDaysLabel } from "../services/storage";
import type { AutomationItem } from "../types/reminder";
import { BrushStrokeRow } from "./BrushStrokeRow";

interface AutomationEditorViewProps {
  presetKind: "tablets" | "auto" | "hydration";
  automations: AutomationItem[];
  onBack: () => void;
  onAddItem: () => void;
  onEditItem: (item: AutomationItem) => void;
}


function formatTime12(hour: number, minute: number): string {
  const d = new Date();
  d.setHours(hour, minute, 0, 0);
  return new Intl.DateTimeFormat("en-US", {
    hour: "numeric",
    minute: "2-digit",
    hour12: true,
  }).format(d);
}

export function AutomationEditorView({
  presetKind,
  automations,
  onBack,
  onAddItem,
  onEditItem,
}: AutomationEditorViewProps) {
  const isTablets = presetKind === "tablets";
  const isHydration = presetKind === "hydration";
  const sectionItems = useMemo(() => {
    return automations
      .filter(
        (a) => a.type === "REMINDER" && (a.category ?? "auto") === presetKind
      )
      .sort((a, b) =>
        a.hour !== b.hour ? a.hour - b.hour : a.minute - b.minute
      );
  }, [automations, presetKind]);

  return (
    <div className="flex min-h-screen flex-col text-[#1E2523]" style={{ backgroundColor: "#E8F5EE", backgroundImage: "radial-gradient(ellipse at 50% 0%, rgba(139,199,169,0.34) 0%, transparent 52%), linear-gradient(180deg, #D9F0E5 0%, #E8F5EE 28%, #F3FAF6 58%, #E6F4EC 82%, #DDEFE6 100%)" }}>
      <div className="mx-auto flex w-full max-w-md flex-1 flex-col">
        {/* Top Bar */}
        <header className="relative flex items-center justify-center px-5 pt-6 pb-4">
          <button
            type="button"
            onClick={onBack}
            aria-label="Back"
            className="absolute left-1 flex h-11 w-11 items-center justify-center rounded-xl text-[#2A3330] transition-colors hover:bg-black/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#4E9D80]"
          >
            <ChevronLeft className="h-6 w-6" />
          </button>
          <h1 className="text-[18px] font-medium tracking-tight text-[#1E2523]">
            {isTablets
              ? "Tablets Reminder"
              : isHydration
                ? "Hydration Reminder"
                : "Auto Reminder"}
          </h1>
        </header>

        {/* Add Button */}
        <div className="px-5 pt-2 pb-4">
          <button
            type="button"
            onClick={onAddItem}
            className="flex min-h-[50px] w-full items-center justify-center gap-2 rounded-[24px] bg-[#4F9878] px-5 py-3 text-[15px] font-semibold text-white shadow-[0_5px_16px_rgba(54,116,85,0.18)] transition-colors hover:bg-[#438568] active:scale-[0.99] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#1E2523]"
          >
            <Plus className="h-5 w-5 stroke-[2.5]" />
            <span>
              {isTablets
                ? "Add Tablet Reminder"
                : isHydration
                  ? "Add Hydration Reminder"
                  : "Add Auto Reminder"}
            </span>
          </button>
        </div>

        {/* Reminder list blends into the full-page mint gradient; no separate white sheet. */}
        <section className="flex flex-1 flex-col bg-transparent px-2.5 pt-5 pb-8">
          <div className="space-y-4">
            {sectionItems.map((item, index) => {
              const dayLabel =
                isTablets && item.mealTiming?.trim()
                  ? item.mealTiming.trim()
                  : isTablets || isHydration
                    ? "Every day"
                    : formatAutomationDaysLabel(item.days);
              const rightLabel = `${dayLabel}\n${formatTime12(item.hour, item.minute)}`;
              return (
                <div
                  key={item.id}
                  className={item.enabled ? undefined : "opacity-60"}
                >
                  <BrushStrokeRow
                    index={index}
                    title={item.title}
                    subtitle={rightLabel}
                    showSerialNumber={false}
                    onClick={() => onEditItem(item)}
                  />
                </div>
              );
            })}
          </div>
        </section>
      </div>
    </div>
  );
}
