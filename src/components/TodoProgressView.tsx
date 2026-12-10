import { ChevronLeft } from "lucide-react";
import { useState } from "react";
import type { TodoItem } from "../types/reminder";
import { TodoTaskCard, type TodoCardStatus } from "./TodoTaskCard";

interface TodoProgressViewProps {
  todos: TodoItem[];
  onBack: () => void;
}

function getStartOfTodayMillis(): number {
  const start = new Date();
  start.setHours(0, 0, 0, 0);
  return start.getTime();
}

type ProgressTab = "completed" | "pending" | "missed";

export function TodoProgressView({
  todos,
  onBack,
}: TodoProgressViewProps) {
  const [activeTab, setActiveTab] = useState<ProgressTab>("completed");

  const startOfToday = getStartOfTodayMillis();

  const completedTodos = todos.filter((item) => item.completed);
  const pendingTodos = todos.filter(
    (item) => !item.completed && (item.dueAt ?? item.createdAt) >= startOfToday
  );
  const missedTodos = todos.filter(
    (item) => !item.completed && (item.dueAt ?? item.createdAt) < startOfToday
  );

  const currentItems =
    activeTab === "completed"
      ? completedTodos
      : activeTab === "pending"
        ? pendingTodos
        : missedTodos;

  const tabs: Array<{ id: ProgressTab; label: string; count: number }> = [
    { id: "completed", label: "Completed", count: completedTodos.length },
    { id: "pending", label: "Pending", count: pendingTodos.length },
    { id: "missed", label: "Missed", count: missedTodos.length },
  ];

  const emptyText =
    activeTab === "completed"
      ? "No completed tasks yet"
      : activeTab === "pending"
        ? "No pending tasks for today"
        : "No missed tasks";

  return (
    <div className="automation-paper-bg flex min-h-screen flex-col text-[#19191D]">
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
          Progress
        </h1>
      </header>

      {/* Edge-to-edge full width tab row attaching both sides to end screen */}
      <div className="w-full py-2.5">
        <div
          role="tablist"
          aria-label="Progress categories"
          className="grid grid-cols-3 gap-1 rounded-none border-y-[2px] border-[#471700] bg-[#FEEBCC] p-1.5"
        >
          {tabs.map((tab) => {
            const selected = activeTab === tab.id;
            return (
              <button
                key={tab.id}
                type="button"
                role="tab"
                aria-selected={selected}
                onClick={() => setActiveTab(tab.id)}
                className={`flex flex-col items-center justify-center rounded-xl py-3 px-2 text-center transition-colors ${
                  selected
                    ? "bg-[#362013] text-[#F3E9D9] shadow-xs"
                    : "text-[#362013]/80 hover:text-[#362013] hover:bg-black/5"
                }`}
              >
                <span className="text-xs font-bold sm:text-[13px]">
                  {tab.label}
                </span>
                <span
                  className={`font-mono-tabular mt-0.5 text-sm font-bold ${
                    selected ? "text-white" : "text-[#B95B1F]"
                  }`}
                >
                  {tab.count}
                </span>
              </button>
            );
          })}
        </div>
      </div>

      <main className="mx-auto flex w-full max-w-3xl flex-1 flex-col px-4 pt-2 pb-12 sm:px-6 md:px-8">
        <div className="mt-2">
          {currentItems.length === 0 ? (
            <div className="flex flex-1 flex-col items-center justify-center py-24 text-center">
              <p className="text-base font-bold text-[#5B4938]">{emptyText}</p>
            </div>
          ) : (
            <ul className="space-y-3.5">
              {currentItems.map((item, index) => {
                const status: TodoCardStatus =
                  activeTab === "completed"
                    ? "Completed"
                    : activeTab === "pending"
                      ? "Pending"
                      : "Missed";
                return (
                  <TodoTaskCard
                    key={item.id}
                    item={item}
                    index={index}
                    status={status}
                    tintByStatus
                    strikeThrough={status === "Completed"}
                  />
                );
              })}
            </ul>
          )}
        </div>
      </main>
    </div>
  );
}
