import { BarChart3, CalendarDays, Plus } from "lucide-react";
import { useState } from "react";
import {
  MOTIVATION_QUOTES,
  pickNextQuoteIndex,
} from "../data/motivationQuotes";
import type { TodoItem } from "../types/reminder";
import { TodoTaskCard } from "./TodoTaskCard";
import { triggerTapHaptic } from "../services/soundEffects";

interface TodoListViewProps {
  todos: TodoItem[];
  onOpenAddTodo: () => void;
  onOpenCalendar: () => void;
  onOpenProgress: () => void;
  onCompleteTodo: (id: string) => void;
  onMarkMissed: (id: string) => void;
}

export function TodoListView({
  todos,
  onOpenAddTodo,
  onOpenCalendar,
  onOpenProgress,
  onCompleteTodo,
  onMarkMissed,
}: TodoListViewProps) {
  const [quoteIndex, setQuoteIndex] = useState<number>(() =>
    pickNextQuoteIndex()
  );

  const currentQuote =
    MOTIVATION_QUOTES[quoteIndex % MOTIVATION_QUOTES.length];

  // Keep overdue tasks visible so users can still record their outcome.
  // Future tasks remain visible but their cards disable completion gestures.
  const activeTodos = todos.filter((item) => !item.completed && !item.missed);

  return (
    <div className="automation-paper-bg relative -top-8 flex min-h-[calc(100vh-80px)] flex-col">
      <header className="mx-auto flex w-full max-w-3xl items-center justify-between gap-4 px-5 pt-8 pb-4 md:px-8">
        <h1 className="text-[28px] font-bold leading-tight tracking-tight text-[#19191D]">
          To Do List
        </h1>

        <div className="flex shrink-0 items-center gap-2.5">
          <button
            type="button"
            onClick={onOpenCalendar}
            aria-label="Task calendar"
            title="Task calendar"
            className="flex h-12 w-12 shrink-0 items-center justify-center rounded-full border-[1.5px] border-[#471700]/35 bg-[#FEEBCC] text-[#362013] shadow-xs transition-transform duration-150 hover:bg-[#FEEBCC]/85 active:scale-95 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#19191D]"
          >
            <CalendarDays className="h-5 w-5 stroke-[2.25]" />
          </button>

          <button
            type="button"
            onClick={onOpenProgress}
            aria-label="Task progress"
            title="Task progress"
            className="flex h-12 w-12 shrink-0 items-center justify-center rounded-full border-[1.5px] border-[#471700]/35 bg-[#FEEBCC] text-[#362013] shadow-xs transition-transform duration-150 hover:bg-[#FEEBCC]/85 active:scale-95 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#19191D]"
          >
            <BarChart3 className="h-5 w-5 stroke-[2.25]" />
          </button>

          <button
            type="button"
            onClick={() => { triggerTapHaptic(); onOpenAddTodo(); }}
            aria-label="Add task"
            className="flex h-12 w-12 shrink-0 items-center justify-center rounded-full bg-[#B95B1F] text-white shadow-xs transition-transform duration-150 hover:opacity-95 active:scale-95 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#19191D]"
          >
            <Plus className="h-6 w-6 stroke-[2.5]" />
          </button>
        </div>
      </header>

      <section aria-label="Motivation quote" className="w-full">
        <svg
          viewBox="0 0 600 20"
          preserveAspectRatio="none"
          aria-hidden="true"
          className="block h-[15px] w-full"
        >
          <path d="M0,10 L600,10 L600,20 L0,20 Z" fill="#EBD2AE" />
          <path
            d="M0,5.2 C28,4.8 46,2.8 74,3.4 C106,4.1 124,6.4 152,5.6 C184,4.7 212,2.4 248,3.1 C276,3.7 294,5.8 318,5.1 C348,4.2 386,2.2 426,3.6 C454,4.6 472,6.8 502,5.4 C534,3.9 566,2.9 600,4.5 L600,14.8 C568,13.6 542,16.4 510,15.2 C476,13.9 448,13.2 414,14.6 C382,15.9 354,17.2 324,15.4 C292,13.6 256,13.4 222,15.1 C190,16.7 164,17.0 132,14.8 C102,12.7 68,13.8 38,15.6 C18,16.7 8,15.2 0,14.4 Z"
            fill="#362013"
          />
        </svg>

        <div className="w-full bg-[#EBD2AE] px-5 py-3.5 md:px-8">
          <button
            type="button"
            onClick={() =>
              setQuoteIndex((prev) => pickNextQuoteIndex(prev))
            }
            aria-label="Next motivation quote"
            className="mx-auto block w-full max-w-3xl text-left focus-visible:outline-2 focus-visible:outline-offset-4 focus-visible:outline-[#3B1A08]"
          >
            <p className="font-serif-greeting text-[19px] font-bold leading-snug text-[#3B1A08] md:text-[21px]">
              “{currentQuote.text}”
            </p>
            <p className="mt-1.5 text-right text-xs font-semibold text-[#5B4938]">
              — {currentQuote.author}
            </p>
          </button>
        </div>

        <svg
          viewBox="0 0 600 20"
          preserveAspectRatio="none"
          aria-hidden="true"
          className="block h-[15px] w-full"
        >
          <path d="M0,0 L600,0 L600,10 L0,10 Z" fill="#EBD2AE" />
          <path
            d="M0,4.6 C32,5.9 64,3.2 98,4.1 C134,5.0 158,6.8 194,5.3 C228,3.9 266,2.9 306,4.4 C342,5.7 368,6.6 404,4.8 C438,3.1 478,3.6 516,5.2 C548,6.5 574,4.1 600,4.9 L600,15.1 C570,16.6 536,14.2 504,15.6 C470,17.1 434,16.2 396,14.3 C362,12.6 332,14.8 294,16.4 C258,17.9 224,15.1 186,14.2 C150,13.3 118,16.5 84,15.8 C52,15.1 24,13.4 0,14.9 Z"
            fill="#362013"
          />
        </svg>
      </section>

      <div className="mx-auto flex w-full max-w-3xl flex-1 flex-col px-5 pt-5 pb-28 md:px-8">
        <main className="flex flex-1 flex-col">
          {activeTodos.length === 0 ? (
            <div className="flex flex-1 flex-col items-center justify-center py-20 text-center">
              <p className="text-lg font-bold text-[#19191D]">No tasks yet</p>
            </div>
          ) : (
            <ul className="space-y-3.5">
              {activeTodos.map((item, index) => (
                <TodoTaskCard
                  key={item.id}
                  item={item}
                  index={index}
                  enableSwipe
                  onCompleteTodo={onCompleteTodo}
                  onMarkMissed={onMarkMissed}
                />
              ))}
            </ul>
          )}
        </main>


      </div>
    </div>
  );
}
