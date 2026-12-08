import { AlarmClock, ListTodo, Settings } from "lucide-react";
import type { TabId } from "../types/reminder";
import { playNavTabSound } from "../services/soundEffects";

interface BottomNavProps {
  selectedTab: TabId | null;
  onSelectTab: (tab: TabId) => void;
  onOpenSettings: () => void;
  settingsSelected: boolean;
}

export function BottomNav({ selectedTab, onSelectTab, onOpenSettings, settingsSelected }: BottomNavProps) {
  const tabs: Array<{ id: TabId; label: string }> = [
    { id: "reminder", label: "Reminder" },
    { id: "automation", label: "Automation" },
    { id: "todo", label: "To Do" },
  ];

  return (
    <div className="pointer-events-none fixed bottom-4 left-0 right-0 z-30 flex items-center justify-center gap-2.5 px-4">
      <nav
        aria-label="Primary navigation"
        className="pointer-events-auto grid min-w-0 w-full max-w-[356px] flex-1 grid-cols-3 items-center rounded-full border border-[#24140B] bg-[#362013] p-1 shadow-[0_8px_22px_rgba(36,20,11,0.22)]"
      >
        {tabs.map((tab) => {
          const selected = !settingsSelected && selectedTab === tab.id;
          return (
            <button
              key={tab.id}
              type="button"
              onClick={() => {
                playNavTabSound(tab.id);
                onSelectTab(tab.id);
              }}
              className={`flex min-h-[54px] flex-col items-center justify-center gap-0.5 rounded-full px-3 py-1.5 text-center transition-colors duration-150 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#E3CEAE] ${
                selected
                  ? "bg-[#E3CEAE] text-[#362013]"
                  : "bg-transparent text-[#DFCAAF] hover:text-[#F3E9D9]"
              }`}
            >
              {tab.id === "reminder" && (
                <AlarmClock
                  className="h-[22px] w-[22px] shrink-0"
                  strokeWidth={selected ? 2.25 : 1.9}
                />
              )}

              {tab.id === "automation" && (
                <span
                  aria-hidden="true"
                  className="inline-block h-[22px] w-[26px] shrink-0 bg-current"
                  style={{
                    WebkitMaskImage: "url('./automation-nodes-icon.png')",
                    maskImage: "url('./automation-nodes-icon.png')",
                    WebkitMaskSize: "contain",
                    maskSize: "contain",
                    WebkitMaskRepeat: "no-repeat",
                    maskRepeat: "no-repeat",
                    WebkitMaskPosition: "center",
                    maskPosition: "center",
                  }}
                />
              )}

              {tab.id === "todo" && (
                <ListTodo
                  className="h-[22px] w-[22px] shrink-0"
                  strokeWidth={selected ? 2.25 : 1.9}
                />
              )}

              <span
                className={`whitespace-nowrap text-[11.5px] leading-tight tracking-tight ${
                  selected ? "font-semibold" : "font-medium"
                }`}
              >
                {tab.label}
              </span>
            </button>
          );
        })}
      </nav>
      <button
        type="button"
        onClick={() => {
          playNavTabSound("todo");
          onOpenSettings();
        }}
        aria-label="Open Settings"
        className={`pointer-events-auto flex h-[60px] w-[60px] shrink-0 items-center justify-center rounded-full border border-[#24140B] shadow-[0_8px_22px_rgba(36,20,11,0.22)] transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#E3CEAE] ${settingsSelected ? "bg-[#E3CEAE] text-[#362013]" : "bg-[#362013] text-[#DFCAAF] hover:bg-[#493020]"}`}
      >
        <Settings className="h-[25px] w-[25px]" strokeWidth={settingsSelected ? 2.25 : 1.9} />
      </button>
    </div>
  );
}
