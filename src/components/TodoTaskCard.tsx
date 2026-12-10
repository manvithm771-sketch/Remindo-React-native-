import { useState } from "react";
import type { TodoItem } from "../types/reminder";

export type TodoCardStatus = "Completed" | "Pending" | "Missed";

interface TodoTaskCardProps {
  item: TodoItem;
  index: number;
  enableSwipe?: boolean;
  status?: TodoCardStatus;
  tintByStatus?: boolean;
  strikeThrough?: boolean;
  onCompleteTodo?: (id: string) => void;
  onMarkMissed?: (id: string) => void;
}

function getDayStart(timestamp: number): number {
  const date = new Date(timestamp);
  date.setHours(0, 0, 0, 0);
  return date.getTime();
}

function getDaysUntilTask(timestamp: number): number {
  const diff = getDayStart(timestamp) - getDayStart(Date.now());
  return Math.max(0, Math.round(diff / 86400000));
}

function formatCardDate(timestamp: number): string {
  return new Intl.DateTimeFormat("en-US", {
    month: "short",
    day: "numeric",
    year: "numeric",
  }).format(new Date(timestamp));
}

function formatCardTime(timestamp: number): string {
  return new Intl.DateTimeFormat("en-US", {
    hour: "numeric",
    minute: "2-digit",
    hour12: true,
  }).format(new Date(timestamp));
}

function buildScratchLines(seedKey: string): ReadonlyArray<{
  d: string;
  strokeWidth: number;
  opacity: number;
  color: string;
}> {
  let seed = 2166136261;
  for (let i = 0; i < seedKey.length; i++) {
    seed ^= seedKey.charCodeAt(i);
    seed = Math.imul(seed, 16777619);
  }
  const nextRand = () => {
    seed = Math.imul(seed ^ (seed >>> 15), 2246822519);
    seed = Math.imul(seed ^ (seed >>> 13), 3266489917);
    seed ^= seed >>> 16;
    return (seed >>> 0) / 4294967296;
  };

  const browns = ["#471700", "#5C2A0C", "#713B18", "#3B1A08"];
  const lines: Array<{
    d: string;
    strokeWidth: number;
    opacity: number;
    color: string;
  }> = [];

  for (let i = 0; i < 28; i++) {
    const x1 = Math.round(nextRand() * 380 + 8);
    const y1 = Math.round(nextRand() * 106 + 6);
    const len = 16 + nextRand() * 38;
    const angle = (nextRand() - 0.5) * Math.PI * 1.1;
    const x2 = Math.round(x1 + Math.cos(angle) * len);
    const y2 = Math.round(y1 + Math.sin(angle) * len);
    const cx = Math.round((x1 + x2) / 2 + (nextRand() - 0.5) * 10);
    const cy = Math.round((y1 + y2) / 2 + (nextRand() - 0.5) * 10);
    lines.push({
      d: `M ${x1} ${y1} Q ${cx} ${cy} ${x2} ${y2}`,
      strokeWidth: 0.9 + nextRand() * 1.1,
      opacity: 0.24 + nextRand() * 0.22,
      color: browns[Math.floor(nextRand() * browns.length)],
    });
  }
  return lines;
}

export function TodoTaskCard({
  item,
  index,
  enableSwipe = false,
  status,
  tintByStatus = false,
  strikeThrough = false,
  onCompleteTodo,
  onMarkMissed,
}: TodoTaskCardProps) {
  const [isSwiping, setIsSwiping] = useState(false);
  const [touchStartX, setTouchStartX] = useState<number | null>(null);
  const [swipeOffset, setSwipeOffset] = useState(0);
  const [futureSwipeDirection, setFutureSwipeDirection] = useState<"left" | "right" | null>(null);

  const assetIndex = (index % 8) + 1;
  const taskDate = item.dueAt ?? item.createdAt;
  const daysUntilTask = getDaysUntilTask(taskDate);
  const isFutureTask = daysUntilTask > 0;
  const scratchLines = buildScratchLines(item.id);
  const offset = isSwiping ? swipeOffset : 0;
  const showRightBack = enableSwipe && isSwiping && offset > 4;
  const showLeftBack = enableSwipe && isSwiping && offset < -4;
  const showFutureBack = enableSwipe && isFutureTask && futureSwipeDirection !== null;
  const futureRevealOffset = futureSwipeDirection === "right" ? 148 : futureSwipeDirection === "left" ? -148 : 0;

  const resetSwipe = () => {
    setIsSwiping(false);
    setTouchStartX(null);
    setSwipeOffset(0);
  };

  const cardBackgroundClass =
    tintByStatus && status === "Completed"
      ? "bg-[#22C55E]"
      : tintByStatus && status === "Pending"
        ? "bg-[#F97316]"
        : tintByStatus && status === "Missed"
          ? "bg-[#EF4444]"
          : "bg-[#FEEBCC]";

  return (
    <li className="relative overflow-hidden rounded-[20px]">
      {enableSwipe && (
        <div
          aria-hidden="true"
          className={`absolute inset-0 flex items-center justify-between rounded-[20px] px-6 transition-colors ${
            isFutureTask && showFutureBack
              ? "bg-[#4A2B16]"
              : showRightBack
                ? "bg-[#053B29]"
                : showLeftBack
                  ? "bg-[#5C0B0B]"
                  : "bg-transparent"
          }`}
        >
          <span
            className={`max-w-[72%] text-[13px] font-bold leading-snug text-white transition-opacity ${
              isFutureTask && futureSwipeDirection === "right" ? "opacity-100" : showRightBack ? "opacity-100" : "opacity-0"
            }`}
          >
            {isFutureTask ? `${daysUntilTask} ${daysUntilTask === 1 ? "day" : "days"} after you complete this task` : "Completed"}
          </span>
          <span
            className={`text-[15px] font-bold tracking-wide text-white transition-opacity ${
              isFutureTask && futureSwipeDirection === "left" ? "opacity-100" : showLeftBack ? "opacity-100" : "opacity-0"
            }`}
          >
            {isFutureTask ? `${daysUntilTask} ${daysUntilTask === 1 ? "day" : "days"} after you complete this task` : "Missed"}
          </span>
        </div>
      )}

      <div
        onPointerDown={
          enableSwipe
            ? (e) => {
                try {
                  e.currentTarget.setPointerCapture(e.pointerId);
                } catch {
                  // Ignore capture errors on synthetic events
                }
                setIsSwiping(true);
                setTouchStartX(e.clientX);
                setSwipeOffset(0);
              }
            : undefined
        }
        onPointerMove={
          enableSwipe
            ? (e) => {
                if (!isSwiping || touchStartX === null) return;
                setSwipeOffset(e.clientX - touchStartX);
              }
            : undefined
        }
        onPointerUp={
          enableSwipe
            ? (e) => {
                if (isSwiping && touchStartX !== null) {
                  const delta = e.clientX - touchStartX;
                  if (isFutureTask) {
                    if (Math.abs(delta) >= 55) {
                      setFutureSwipeDirection(delta > 0 ? "right" : "left");
                    } else if (futureSwipeDirection !== null) {
                      setFutureSwipeDirection(null);
                    }
                  } else {
                    const cardWidth = e.currentTarget.offsetWidth;
                    const commitThreshold = cardWidth > 0 ? Math.max(64, Math.min(120, cardWidth * 0.28)) : 90;
                    if (delta >= commitThreshold) onCompleteTodo?.(item.id);
                    else if (delta <= -commitThreshold) onMarkMissed?.(item.id);
                  }
                }
                try {
                  if (e.currentTarget.hasPointerCapture(e.pointerId)) {
                    e.currentTarget.releasePointerCapture(e.pointerId);
                  }
                } catch {
                  // Ignore release errors
                }
                resetSwipe();
              }
            : undefined
        }
        onPointerCancel={enableSwipe ? resetSwipe : undefined}
        style={{
          transform: enableSwipe && isFutureTask
            ? (isSwiping ? `translateX(${offset}px)` : `translateX(${futureRevealOffset}px)`)
            : enableSwipe && isSwiping ? `translateX(${offset}px)` : undefined,
        }}
        className={`relative overflow-hidden rounded-[20px] border-[2px] border-[#471700] select-none ${
          enableSwipe ? "touch-pan-y" : ""
        } ${enableSwipe && !isSwiping ? "transition-transform duration-150" : ""} ${cardBackgroundClass}`}
      >
        <svg
          viewBox="0 0 400 120"
          preserveAspectRatio="none"
          aria-hidden="true"
          className="pointer-events-none absolute inset-0 h-full w-full"
        >
          {scratchLines.map((line, scratchIdx) => (
            <path
              key={scratchIdx}
              d={line.d}
              fill="none"
              stroke={line.color}
              strokeWidth={line.strokeWidth}
              strokeOpacity={line.opacity}
              strokeLinecap="round"
            />
          ))}
        </svg>

        <div className="relative z-10 flex min-h-[76px] flex-col justify-center px-3.5 py-2.5">
          <div className="relative flex min-h-[54px] items-end justify-between gap-3 px-4 py-2.5">
            <img
              src={`./brush-strokes/brush-${assetIndex}.png`}
              alt=""
              aria-hidden="true"
              className="pointer-events-none absolute inset-0 h-full w-full select-none object-fill"
            />
            <p
              className={`relative z-10 min-w-0 flex-1 self-center text-[16.5px] font-bold leading-snug break-words text-[#1E1916] ${
                strikeThrough ? "line-through decoration-2" : ""
              }`}
            >
              {item.title}
            </p>
            {(status !== undefined || item.dueAt !== undefined) && (
              <div className="relative z-10 flex shrink-0 flex-col items-end justify-between self-stretch gap-1.5">
                {status !== undefined ? (
                  <span
                    className={`text-[11px] font-bold leading-none tracking-tight ${
                      status === "Completed"
                        ? "text-[#15803D]"
                        : status === "Pending"
                          ? "text-[#C2410C]"
                          : "text-[#B91C1C]"
                    }`}
                  >
                    {status}
                  </span>
                ) : (
                  <span aria-hidden="true" />
                )}
                {item.dueAt !== undefined && (
                  <span className="flex flex-col items-end gap-1 font-mono-tabular text-[11px] font-bold leading-none tracking-tight text-[#1E1916]/80">
                    {item.hasTime && <span>{formatCardTime(item.dueAt)}</span>}
                    <span>{formatCardDate(item.dueAt)}</span>
                  </span>
                )}
              </div>
            )}
          </div>
        </div>
      </div>
    </li>
  );
}
