import { useEffect } from "react";
import {
  ArrowLeft,
  ArrowRight,
  Ban,
  Bell,
  Smartphone,
  AlarmClock,
  Phone,
  ChevronRight,
} from "lucide-react";
import type { RequiredPermissionStatus } from "../services/storage";
import { RequiredPermissionsStore } from "../services/storage";

interface SettingsPermissionsViewProps {
  status: RequiredPermissionStatus;
  onRefresh: () => void;
  onBack: () => void;
}

const permissionItems = [
  {
    id: "notifications" as const,
    title: "Notifications",
    purpose: "Used to send reminder and To do notifications.",
    action: () => RequiredPermissionsStore.requestNotifications(),
    actionLabel: "Allow notifications",
    Icon: Bell,
    cardStyle: "permission-card-green",
  },
  {
    id: "exactAlarms" as const,
    title: "Alarms & reminders",
    purpose: "Needed for accurate reminder scheduling time.",
    action: () => RequiredPermissionsStore.openExactAlarmSettings(),
    actionLabel: "Open alarm settings",
    Icon: AlarmClock,
    cardStyle: "permission-card-olive",
  },
  {
    id: "phoneState" as const,
    title: "Phone status",
    purpose: "Used only for that calling-account availability check. Remindo does not use this permission to read your call history or contacts.",
    action: () => RequiredPermissionsStore.requestPhoneStatePermission(),
    actionLabel: "Allow phone status",
    Icon: Smartphone,
    cardStyle: "permission-card-red",
  },
  {
    id: "callingAccount" as const,
    title: "Reminder calling account",
    purpose: "Required for Remindo's reminder-call. This is enabled from Android Calling Accounts.",
    action: () => RequiredPermissionsStore.openCallingAccountSetup(),
    actionLabel: "Open calling account settings",
    Icon: Phone,
    cardStyle: "permission-card-dark",
  },
];

export function SettingsPermissionsView({ status, onRefresh, onBack }: SettingsPermissionsViewProps) {
  useEffect(() => {
    const refresh = () => onRefresh();
    window.addEventListener("focus", refresh);
    window.addEventListener("pageshow", refresh);
    window.addEventListener("remindo-permissions-updated", refresh);
    const pollId = window.setInterval(refresh, 1200);
    return () => {
      window.removeEventListener("focus", refresh);
      window.removeEventListener("pageshow", refresh);
      window.removeEventListener("remindo-permissions-updated", refresh);
      window.clearInterval(pollId);
    };
  }, [onRefresh]);

  return (
    <main className="settings-universe-dust-bg min-h-screen w-full bg-black px-5 pb-28 pt-[calc(env(safe-area-inset-top)+0px)] text-white">
      <header className="relative flex min-h-12 items-center justify-center">
        <button
          type="button"
          onClick={onBack}
          aria-label="Back to Settings"
          className="absolute left-0 flex h-10 w-10 items-center justify-center rounded-full text-white hover:bg-[#242426] focus-visible:outline-2 focus-visible:outline-white"
        >
          <ArrowLeft className="h-6 w-6" />
        </button>
        <h1 className="text-center text-[25px] font-semibold tracking-tight">Permissions</h1>
      </header>

      <section className="mx-auto mt-5 w-full max-w-[560px]">
        <div className="space-y-5">
          {permissionItems.map((item) => {
            const granted = status[item.id];
            const Icon = item.Icon;
            return (
              <article key={item.id} className={`permission-reference-card ${item.cardStyle}`}>
                <div className="permission-reference-icon">
                  <Icon className="h-6 w-6" strokeWidth={1.8} />
                </div>
                <div className="mt-3 flex flex-wrap items-center justify-between gap-x-3 gap-y-2">
                  <h3 className="text-[17px] font-extrabold leading-tight">{item.title}</h3>
                  <span className={`text-[12px] font-bold ${granted ? "text-[#B7DDBB]" : "text-[#E8D9B7]"}`}>
                    {granted ? "Enabled" : "Not enabled"}
                  </span>
                </div>
                <p className="mt-2 text-[14px] font-medium leading-[1.55] text-[#E8E3D2]">
                  <span className="mr-2 text-[#A6A08C]">•</span>
                  {item.purpose}
                </p>
                {!granted && (
                  <button
                    type="button"
                    onClick={item.action}
                    className="permission-reference-action mt-4 inline-flex min-h-10 items-center gap-2 rounded-xl px-4 text-[13px] font-bold focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-white"
                  >
                    {item.actionLabel}
                    <ChevronRight className="h-4 w-4" />
                  </button>
                )}
              </article>
            );
          })}
        </div>
      </section>
    </main>
  );
}
