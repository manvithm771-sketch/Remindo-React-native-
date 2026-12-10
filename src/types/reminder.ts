export type RepeatMode = "None" | "Daily" | "Weekly";

export interface ReminderItem {
  id: string;
  title: string;
  timeMillis: number;
  startAt?: number;
  language: string;
  repeat: RepeatMode;
  enabled: boolean;
  description: string;
  completedOccurrenceAt?: number;
  hiddenFromHome?: boolean;
}

export type AutomationType = "REMINDER" | "WEATHER";

export interface AutomationItem {
  id: string;
  startAt?: number;
  type: AutomationType;
  category?: "tablets" | "auto" | "hydration";
  title: string;
  subtitle?: string;
  mealTiming?: string;
  city: string;
  hour: number;
  minute: number;
  days?: number[];
  language: string;
  enabled: boolean;
}

export interface WeatherSettings {
  city: string;
  language: string;
  enabled: boolean;
}

export interface TodoItem {
  id: string;
  title: string;
  completed: boolean;
  missed?: boolean;
  createdAt: number;
  dueAt?: number;
  hasTime?: boolean;
}


export type TabId = "reminder" | "automation" | "todo";

export type ActiveScreen =
  | { kind: "home" }
  | { kind: "reminders-calendar" }
  | { kind: "reminders" }
  | { kind: "detail"; item: ReminderItem; index: number }
  | { kind: "editor"; item: ReminderItem | null }
  | { kind: "automation" }
  | { kind: "weather-report" }
  | { kind: "dropbuy" }
  | { kind: "add-weather"; item?: AutomationItem | null }
  | { kind: "automation-editor"; presetKind: "tablets" | "auto" | "hydration" }
  | {
      kind: "automation-item-editor";
      presetKind: "tablets" | "auto" | "hydration";
      item: AutomationItem | null;
    }
  | { kind: "todo" }
  | { kind: "todo-editor" }
  | { kind: "todo-calendar" }
  | { kind: "todo-progress" }
  | { kind: "settings" }
  | { kind: "settings-faq" }
  | { kind: "settings-permissions" }
  | { kind: "settings-feedback" }
  | { kind: "settings-privacy" };

export interface IncomingCallPayload {
  id: string;
  title: string;
  spokenMessage: string;
  firstName?: string;
  occurrenceTimeMillis?: number;
}

export interface UserAccount {
  firstName: string;
  phoneNumber: string;
  email: string;
  city: string;
  createdAt: number;
}
