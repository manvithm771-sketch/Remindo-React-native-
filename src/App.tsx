import { useCallback, useEffect, useRef, useState } from "react";
import type {
  ActiveScreen,
  AutomationItem,
  IncomingCallPayload,
  ReminderItem,
  TodoItem,
  TabId,
  WeatherSettings,
} from "./types/reminder";
import {
  AutomationStore,
  ReminderStore,
  TodoStore,
  WeatherSettingsStore,
  RequiredPermissionsStore,
  type RequiredPermissionStatus,
} from "./services/storage";
import { useCallScheduler } from "./hooks/useCallScheduler";
import { BottomNav } from "./components/BottomNav";
import { ReminderHomeView } from "./components/ReminderHomeView";
import { RemindersCalendarView } from "./components/RemindersCalendarView";
import { RemindersListView } from "./components/RemindersListView";
import { ReminderDetailView } from "./components/ReminderDetailView";
import { ReminderEditorView } from "./components/ReminderEditorView";
import { AutomationView } from "./components/AutomationView";
import { DropbuyView } from "./components/DropbuyView";
import { AutomationEditorView } from "./components/AutomationEditorView";
import { AutomationItemEditorView } from "./components/AutomationItemEditorView";
import { WeatherReportView } from "./components/WeatherReportView";
import { AddWeatherView } from "./components/AddWeatherView";
import { TodoListView } from "./components/TodoListView";
import { TodoEditorView } from "./components/TodoEditorView";
import { TodoCalendarView } from "./components/TodoCalendarView";
import { TodoProgressView } from "./components/TodoProgressView";
import { IncomingCallOverlay } from "./components/IncomingCallOverlay";
import { OnboardingAccountView } from "./components/OnboardingAccountView";
import { UserAccountStore } from "./services/storage";
import { PermissionsOnboardingView } from "./components/PermissionsOnboardingView";
import { SettingsView } from "./components/SettingsView";
import { SettingsInfoView } from "./components/SettingsInfoView";
import { SettingsPermissionsView } from "./components/SettingsPermissionsView";
import { FeedbackView } from "./components/FeedbackView";
import { PrivacyPolicyView } from "./components/PrivacyPolicyView";

function resolveTab(screen: ActiveScreen): TabId {
  if (
    screen.kind === "home" ||
    screen.kind === "reminders" ||
    screen.kind === "detail" ||
    screen.kind === "editor" ||
    screen.kind === "reminders-calendar"
  ) {
    return "reminder";
  }
  if (
    screen.kind === "automation" ||
    screen.kind === "weather-report" ||
    screen.kind === "dropbuy" ||
    screen.kind === "add-weather" ||
    screen.kind === "automation-editor" ||
    screen.kind === "automation-item-editor"
  ) {
    return "automation";
  }
  return "todo";
}

export function App() {
  const [screen, setScreen] = useState<ActiveScreen>({ kind: "home" });
  const screenBeforeSettings = useRef<ActiveScreen>({ kind: "home" });
  const [userAccount, setUserAccount] = useState(() => UserAccountStore.get());

  useEffect(() => {
    if (screen.kind !== "settings") return;
    window.history.pushState({ remindoSettings: true }, "", "#settings");
    const handleSettingsBack = () => {
      setScreen(screenBeforeSettings.current);
    };
    window.addEventListener("popstate", handleSettingsBack);
    return () => window.removeEventListener("popstate", handleSettingsBack);
  }, [screen.kind]);

  useEffect(() => {
    if (!window.RemindoNative?.setStatusBarBackground) return;
    // Keep the Android status-bar strip the same colour as the active page.
    // These are the actual top-edge colours of the mint pages; all other
    // Remindo screens use the app's tan background.
    const statusBarColor = !userAccount
      ? "#161E67"
      : screen.kind === "settings" || screen.kind === "settings-faq" || screen.kind === "settings-permissions" || screen.kind === "settings-feedback" || screen.kind === "settings-privacy"
        ? "UNIVERSE_DUST"
        : screen.kind === "dropbuy"
          ? "UNIVERSE_DUST"
          : screen.kind === "reminders-calendar" || screen.kind === "todo-calendar"
            ? "UNIVERSE_DUST"
            : screen.kind === "automation-editor" || screen.kind === "automation-item-editor" || screen.kind === "weather-report" || screen.kind === "add-weather" || screen.kind === "todo-editor" || screen.kind === "editor"
            ? "#CFF1D8"
            : "#FADFB6";
    window.RemindoNative.setStatusBarBackground(statusBarColor);
  }, [screen, userAccount]);



  const [permissionStatus, setPermissionStatus] = useState<RequiredPermissionStatus>(() => RequiredPermissionsStore.get());
  const refreshPermissionStatus = useCallback(() => {
    setPermissionStatus(RequiredPermissionsStore.get());
  }, []);
  const [reminders, setReminders] = useState<ReminderItem[]>(() =>
    ReminderStore.all()
  );
  const [todos, setTodos] = useState<TodoItem[]>(() => TodoStore.all());
  const [automations, setAutomations] = useState<AutomationItem[]>(() =>
    AutomationStore.all()
  );
  const [weatherSettings, setWeatherSettings] = useState<WeatherSettings>(() =>
    WeatherSettingsStore.get()
  );
  const [activeCall, setActiveCall] = useState<IncomingCallPayload | null>(
    null
  );
  const [toast, setToast] = useState<string | null>(null);

  useEffect(() => {
    if (!userAccount || !RequiredPermissionsStore.isNative()) return;
    const refresh = () => refreshPermissionStatus();
    refresh();
    window.addEventListener("focus", refresh);
    window.addEventListener("pageshow", refresh);
    window.addEventListener("remindo-permissions-updated", refresh);
    return () => {
      window.removeEventListener("focus", refresh);
      window.removeEventListener("pageshow", refresh);
      window.removeEventListener("remindo-permissions-updated", refresh);
    };
  }, [userAccount, refreshPermissionStatus]);

  const showToast = useCallback((message: string) => {
    setToast(message);
  }, []);

  useEffect(() => {
    if (!toast) return;
    const id = window.setTimeout(() => setToast(null), 2600);
    return () => window.clearTimeout(id);
  }, [toast]);

  // Native Telecom handles one-time reminder completion outside the WebView.
  // Refresh persisted state when the app returns so completed reminders vanish
  // from the visible list.
  useEffect(() => {
    const syncNativeReminderState = () => {
      if (document.visibilityState === "hidden") return;
      setReminders(ReminderStore.all());
    };
    window.addEventListener("focus", syncNativeReminderState);
    window.addEventListener("pageshow", syncNativeReminderState);
    document.addEventListener("visibilitychange", syncNativeReminderState);
    return () => {
      window.removeEventListener("focus", syncNativeReminderState);
      window.removeEventListener("pageshow", syncNativeReminderState);
      document.removeEventListener("visibilitychange", syncNativeReminderState);
    };
  }, []);

  const handleUpdateReminders = useCallback(
    (updater: (prev: ReminderItem[]) => ReminderItem[]) => {
      setReminders((prev) => {
        const next = updater(prev);
        ReminderStore.saveAll(next);
        return next;
      });
    },
    []
  );

  const handleTriggerCall = useCallback((payload: IncomingCallPayload) => {
    if (typeof window !== "undefined" && window.RemindoNative) {
      const started = window.RemindoNative.requestIncomingCall(
        payload.title,
        payload.spokenMessage,
        userAccount?.firstName ?? ""
      );
      if (!started) showToast("Android could not start the reminder call. Check Calling Accounts setup.");
      return;
    }
    setActiveCall({ ...payload, firstName: userAccount?.firstName ?? "" });
  }, [showToast, userAccount]);

  useCallScheduler({
    reminders,
    automations,
    weatherSettings,
    firstName: userAccount?.firstName ?? "",
    onUpdateReminders: handleUpdateReminders,
    onTriggerCall: handleTriggerCall,
  });

  const selectedTab =
    screen.kind === "settings" || screen.kind === "settings-faq" || screen.kind === "settings-permissions" || screen.kind === "settings-privacy" || screen.kind === "settings-feedback"
      ? resolveTab(screenBeforeSettings.current)
      : resolveTab(screen);
  const showBottomNav =
    screen.kind !== "reminders-calendar" &&
    screen.kind !== "todo-editor" &&
    screen.kind !== "todo-calendar" &&
    screen.kind !== "todo-progress" &&
    screen.kind !== "editor" &&
    screen.kind !== "detail" &&
    screen.kind !== "weather-report" &&
    screen.kind !== "dropbuy" &&
    screen.kind !== "add-weather" &&
    screen.kind !== "automation-editor" &&
    screen.kind !== "automation-item-editor" &&
    screen.kind !== "settings-faq" &&
    screen.kind !== "settings-permissions" &&
    screen.kind !== "settings-feedback" &&
    screen.kind !== "settings-privacy";

  const handleSelectTab = (tab: TabId) => {
    if (tab === "reminder") setScreen({ kind: "home" });
    else if (tab === "automation") setScreen({ kind: "automation" });
    else setScreen({ kind: "todo" });
  };

  if (!userAccount) {
    return (
      <OnboardingAccountView
        onComplete={(account) => {
          const savedAccount = UserAccountStore.save(account);
          const nextWeatherSettings = {
            ...WeatherSettingsStore.get(),
            city: savedAccount.city,
          };
          WeatherSettingsStore.save(nextWeatherSettings);
          setWeatherSettings(nextWeatherSettings);
          setUserAccount(savedAccount);
        }}
      />
    );
  }

  if (
    userAccount &&
    RequiredPermissionsStore.isNative() &&
    (!permissionStatus.notifications || !permissionStatus.exactAlarms || !permissionStatus.phoneState || !permissionStatus.callingAccount)
  ) {
    return <PermissionsOnboardingView status={permissionStatus} onRefresh={refreshPermissionStatus} />;
  }

  return (
    <div
      className={`min-h-screen ${
        screen.kind === "settings" || screen.kind === "settings-faq" || screen.kind === "settings-permissions" || screen.kind === "settings-privacy" || screen.kind === "settings-feedback"
          ? "bg-black text-white"
          : screen.kind === "reminders-calendar" || screen.kind === "todo-calendar"
            ? "black-universe-dust-bg text-white"
            : selectedTab === "reminder"
              ? "bg-[#FADFB6] text-[#19191D]"
              : selectedTab === "automation"
                ? "bg-[#FADFB6] text-[#19191D]"
                : "bg-[#FADFB6] text-[#19191D]"
      }`}
    >
      {screen.kind === "settings" && (
        <SettingsView
          userAccount={userAccount}
          onSaveProfile={(profile) => {
            const saved = UserAccountStore.save({
              ...userAccount,
              firstName: profile.firstName,
              email: profile.email,
            });
            setUserAccount(saved);
          }}
          onToast={showToast}
          onOpenFaq={() => setScreen({ kind: "settings-faq" })}
          onOpenPermissions={() => setScreen({ kind: "settings-permissions" })}
          onOpenFeedback={() => setScreen({ kind: "settings-feedback" })}
          onOpenPrivacy={() => setScreen({ kind: "settings-privacy" })}
        />
      )}

      {(screen.kind === "settings-faq") && (
        <SettingsInfoView
          page="faq"
          onBack={() => setScreen({ kind: "settings" })}
        />
      )}

      {screen.kind === "settings-privacy" && (
        <PrivacyPolicyView onBack={() => setScreen({ kind: "settings" })} />
      )}

      {screen.kind === "settings-feedback" && (
        <FeedbackView
          onBack={() => setScreen({ kind: "settings" })}
          onToast={showToast}
        />
      )}

      {screen.kind === "settings-permissions" && (
        <SettingsPermissionsView
          status={permissionStatus}
          onRefresh={refreshPermissionStatus}
          onBack={() => setScreen({ kind: "settings" })}
        />
      )}

      {screen.kind === "home" && (
        <ReminderHomeView
          reminders={reminders}
          onAddReminder={() => setScreen({ kind: "editor", item: null })}
          onOpenCalendar={() => setScreen({ kind: "reminders-calendar" })}
          onSelectReminder={(item, index) =>
            setScreen({ kind: "detail", item, index })
          }
        />
      )}

      {screen.kind === "todo" && (
        <TodoListView
          todos={todos}
          onOpenAddTodo={() => setScreen({ kind: "todo-editor" })}
          onOpenCalendar={() => setScreen({ kind: "todo-calendar" })}
          onOpenProgress={() => setScreen({ kind: "todo-progress" })}
          onCompleteTodo={(id) => {
            const task = todos.find((item) => item.id === id);
            if (!task) return;
            const taskDate = new Date(task.dueAt ?? task.createdAt);
            const today = new Date();
            taskDate.setHours(0, 0, 0, 0);
            today.setHours(0, 0, 0, 0);
            if (taskDate.getTime() > today.getTime()) return;
            setTodos(TodoStore.markCompleted(id));
          }}
          onMarkMissed={(id) => {
            const task = todos.find((item) => item.id === id);
            if (!task) return;
            const taskDate = new Date(task.dueAt ?? task.createdAt);
            const today = new Date();
            taskDate.setHours(0, 0, 0, 0);
            today.setHours(0, 0, 0, 0);
            if (taskDate.getTime() > today.getTime()) return;
            setTodos(TodoStore.markMissed(id));
          }}
        />
      )}

      {screen.kind === "todo-editor" && (
        <TodoEditorView
          onBack={() => setScreen({ kind: "todo" })}
          onSave={(title, dueAt, hasTime) => {
            setTodos(TodoStore.add(title, dueAt, hasTime));
            showToast("Task added.");
            setScreen({ kind: "todo" });
          }}
          onToast={showToast}
        />
      )}

      {screen.kind === "todo-calendar" && (
        <TodoCalendarView todos={todos} onBack={() => setScreen({ kind: "todo" })} />
      )}

      {screen.kind === "todo-progress" && (
        <TodoProgressView todos={todos} onBack={() => setScreen({ kind: "todo" })} />
      )}

      {screen.kind === "reminders-calendar" && (
        <RemindersCalendarView
          reminders={reminders}
          automations={automations}
          onBack={() => setScreen({ kind: "home" })}
        />
      )}

      {screen.kind === "detail" && (
        <ReminderDetailView
          item={reminders.find((r) => r.id === screen.item.id) ?? screen.item}
          index={screen.index}
          onBack={() => setScreen({ kind: "home" })}
          onEdit={(item) => setScreen({ kind: "editor", item })}
          onDelete={(id) => {
            setReminders(ReminderStore.delete(id));
            showToast("Reminder deleted.");
            setScreen({ kind: "home" });
          }}
        />
      )}

      {screen.kind === "reminders" && (
        <RemindersListView
          reminders={reminders}
          onBack={() => setScreen({ kind: "home" })}
          onCreate={() => setScreen({ kind: "editor", item: null })}
          onEdit={(item) => setScreen({ kind: "editor", item })}
          onToggleEnabled={(id, enabled) => {
            setReminders(ReminderStore.setEnabled(id, enabled));
          }}
          onDelete={(id) => {
            setReminders(ReminderStore.delete(id));
          }}
        />
      )}

      {screen.kind === "editor" && (
        <ReminderEditorView
          item={screen.item}
          onBack={() => setScreen({ kind: "home" })}
          onSave={(item) => {
            setReminders(ReminderStore.save({ ...item, startAt: screen.item?.startAt ?? item.timeMillis }));
            showToast(screen.item ? "Reminder saved." : "Reminder added.");
            setScreen({ kind: "home" });
          }}
          onToast={showToast}
        />
      )}

      {screen.kind === "automation" && (
        <AutomationView
          defaultCity={weatherSettings.city}
          onOpenSetup={(presetKind) =>
            setScreen({ kind: "automation-editor", presetKind })
          }
          onOpenWeather={() => setScreen({ kind: "weather-report" })}
          onOpenDropbuy={() => setScreen({ kind: "dropbuy" })}
        />
      )}

      {screen.kind === "dropbuy" && (
        <DropbuyView onBack={() => setScreen({ kind: "automation" })} />
      )}

      {screen.kind === "weather-report" && (
        <WeatherReportView
          weatherSettings={weatherSettings}
          weatherAutomations={automations.filter((a) => a.type === "WEATHER")}
          onBack={() => setScreen({ kind: "automation" })}
          onSaveWeather={(next) => {
            WeatherSettingsStore.save(next);
            setWeatherSettings(next);
          }}
          onOpenAddWeather={() => setScreen({ kind: "add-weather", item: null })}
          onEditWeatherAutomation={(item) =>
            setScreen({ kind: "add-weather", item })
          }
          onToast={showToast}
        />
      )}

      {screen.kind === "add-weather" && (
        <AddWeatherView
          defaultCity={weatherSettings.city}
          item={screen.item ?? null}
          onBack={() => setScreen({ kind: "weather-report" })}
          onSave={(item, resolvedCity) => {
            setAutomations(AutomationStore.save({ ...item, startAt: screen.item?.startAt ?? Date.now() }));
            const nextWeather: WeatherSettings = {
              city: resolvedCity,
              language: "en",
              enabled: true,
            };
            WeatherSettingsStore.save(nextWeather);
            setWeatherSettings(nextWeather);
            showToast(`Weather added for ${resolvedCity}.`);
            setScreen({ kind: "weather-report" });
          }}
          onDelete={(id) => {
            setAutomations(AutomationStore.delete(id));
            setScreen({ kind: "weather-report" });
          }}
          onToast={showToast}
        />
      )}

      {screen.kind === "automation-editor" && (
        <AutomationEditorView
          presetKind={screen.presetKind}
          automations={automations}
          onBack={() => setScreen({ kind: "automation" })}
          onAddItem={() =>
            setScreen({
              kind: "automation-item-editor",
              presetKind: screen.presetKind,
              item: null,
            })
          }
          onEditItem={(item) =>
            setScreen({
              kind: "automation-item-editor",
              presetKind: screen.presetKind,
              item,
            })
          }
        />
      )}

      {screen.kind === "automation-item-editor" && (
        <AutomationItemEditorView
          presetKind={screen.presetKind}
          item={screen.item}
          onBack={() =>
            setScreen({
              kind: "automation-editor",
              presetKind: screen.presetKind,
            })
          }
          onSave={(item) => {
            setAutomations(AutomationStore.save({ ...item, startAt: screen.item?.startAt ?? Date.now() }));
            showToast("Daily automation saved.");
            setScreen({
              kind: "automation-editor",
              presetKind: screen.presetKind,
            });
          }}
          onDelete={(id) => {
            setAutomations(AutomationStore.delete(id));
            setScreen({
              kind: "automation-editor",
              presetKind: screen.presetKind,
            });
          }}
          onToast={showToast}
        />
      )}

      {showBottomNav && (
        <BottomNav
          selectedTab={screen.kind === "settings" ? null : selectedTab}
          onSelectTab={handleSelectTab}
          onOpenSettings={() => {
            screenBeforeSettings.current = screen;
            setScreen({ kind: "settings" });
          }}
          settingsSelected={screen.kind === "settings"}
        />
      )}

      {toast && (
        <div
          role="status"
          aria-live="polite"
          className="fixed bottom-20 left-1/2 z-40 -translate-x-1/2 rounded-xl bg-[#19191D] px-4 py-2.5 text-sm font-medium text-white shadow-md"
        >
          {toast}
        </div>
      )}

      {activeCall && (
        <IncomingCallOverlay
          call={activeCall}
          onAnswered={() => {
            if (reminders.some((item) => item.id === activeCall.id)) {
              setReminders(ReminderStore.markOccurrenceCompleted(
                activeCall.id,
                activeCall.occurrenceTimeMillis ?? Date.now()
              ));
            }
          }}
          onEnded={() => {
            if (reminders.some((item) => item.id === activeCall.id)) {
              setReminders(ReminderStore.markOccurrenceCompleted(
                activeCall.id,
                activeCall.occurrenceTimeMillis ?? Date.now()
              ));
            }
          }}
          onClose={() => setActiveCall(null)}
        />
      )}
    </div>
  );
}

export default App;
