import { useEffect, useRef } from "react";
import type {
  AutomationItem,
  IncomingCallPayload,
  ReminderItem,
  WeatherSettings,
} from "../types/reminder";
import { advanceOccurrence } from "../services/storage";
import { buildWeatherReport } from "../services/weather";

interface UseCallSchedulerParams {
  reminders: ReminderItem[];
  automations: AutomationItem[];
  weatherSettings: WeatherSettings;
  firstName: string;
  onUpdateReminders: (updater: (prev: ReminderItem[]) => ReminderItem[]) => void;
  onTriggerCall: (payload: IncomingCallPayload) => void;
}

function minuteKey(date: Date): string {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, "0");
  const d = String(date.getDate()).padStart(2, "0");
  const h = String(date.getHours()).padStart(2, "0");
  const min = String(date.getMinutes()).padStart(2, "0");
  return `${y}-${m}-${d}-${h}-${min}`;
}

function notifyBrowser(title: string): void {
  if (typeof window !== "undefined" && "Notification" in window && Notification.permission === "granted") {
    try {
      new Notification("Call Reminder", {
        body: `Incoming reminder call: ${title}`,
      });
    } catch {
      // Ignore notification errors
    }
  }
}

export function useCallScheduler({
  reminders,
  automations,
  weatherSettings,
  firstName,
  onUpdateReminders,
  onTriggerCall,
}: UseCallSchedulerParams): void {
  const firedKeysRef = useRef<Set<string>>(new Set());
  const latestRef = useRef({
    reminders,
    automations,
    weatherSettings,
    firstName,
    onUpdateReminders,
    onTriggerCall,
  });

  latestRef.current = {
    reminders,
    automations,
    weatherSettings,
    firstName,
    onUpdateReminders,
    onTriggerCall,
  };

  useEffect(() => {
    // Android AlarmManager owns scheduling in the APK. Browser timers are only
    // used when the React frontend runs outside the Android host.
    if (typeof window !== "undefined" && window.RemindoNative) return;

    const tick = () => {
      const {
        reminders: currentReminders,
        automations: currentAutomations,
        weatherSettings: currentWeather,
        firstName: currentFirstName,
        onUpdateReminders: updateReminders,
        onTriggerCall: triggerCall,
      } = latestRef.current;

      const nowMs = Date.now();
      const nowDate = new Date(nowMs);
      const currentMinute = minuteKey(nowDate);

      for (const item of currentReminders) {
        if (!item.enabled) continue;
        if (item.timeMillis <= nowMs && nowMs - item.timeMillis <= 90_000) {
          const dedupeKey = `rem-${item.id}-${item.timeMillis}`;
          if (firedKeysRef.current.has(dedupeKey)) continue;
          firedKeysRef.current.add(dedupeKey);

          if (item.repeat === "Daily" || item.repeat === "Weekly") {
            const nextTime = advanceOccurrence(item.timeMillis, item.repeat, nowMs);
            updateReminders((prev) =>
              prev.map((r) => (r.id === item.id ? { ...r, timeMillis: nextTime } : r))
            );
          }

          notifyBrowser(item.title);
          triggerCall({
            id: item.id,
            title: item.title,
            spokenMessage: item.description.trim() || item.title,
            occurrenceTimeMillis: item.timeMillis,
          });
        }
      }

      for (const auto of currentAutomations) {
        if (!auto.enabled) continue;
        if (
          auto.days &&
          auto.days.length > 0 &&
          !auto.days.includes(nowDate.getDay())
        ) {
          continue;
        }
        if (nowDate.getHours() === auto.hour && nowDate.getMinutes() === auto.minute) {
          const dedupeKey = `auto-${auto.id}-${currentMinute}`;
          if (firedKeysRef.current.has(dedupeKey)) continue;
          firedKeysRef.current.add(dedupeKey);

          if (auto.type === "REMINDER") {
            const spokenParts = [
              auto.title,
              auto.mealTiming?.trim(),
              auto.subtitle?.trim(),
            ].filter(Boolean);
            notifyBrowser(auto.title);
            triggerCall({
              id: auto.id,
              title: auto.title,
              spokenMessage: spokenParts.join(". ") || auto.title,
            });
          } else if (auto.type === "WEATHER" && auto.city.trim()) {
            buildWeatherReport(auto.city, currentFirstName)
              .then((report) => {
                notifyBrowser("Weather");
                triggerCall({
                  id: auto.id,
                  title: "Weather",
                  spokenMessage: report,
                });
              })
              .catch(() => {});
          }
        }
      }

      if (
        currentWeather.enabled &&
        currentWeather.city.trim() &&
        nowDate.getHours() === 8 &&
        nowDate.getMinutes() === 0
      ) {
        const dedupeKey = `weather-8am-${currentMinute}`;
        if (!firedKeysRef.current.has(dedupeKey)) {
          firedKeysRef.current.add(dedupeKey);
          buildWeatherReport(currentWeather.city, currentFirstName)
            .then((report) => {
              notifyBrowser("Weather");
              triggerCall({
                id: "daily-weather-8am",
                title: "Weather",
                spokenMessage: report,
              });
            })
            .catch(() => {});
        }
      }
    };

    tick();
    const intervalId = window.setInterval(tick, 1000);
    return () => window.clearInterval(intervalId);
  }, []);
}
