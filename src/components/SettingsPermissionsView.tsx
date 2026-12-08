import { useEffect } from "react";
import {
  ArrowLeft,
  Bell,
  CheckCircle2,
  ChevronRight,
  Clock3,
  Phone,
  PhoneCall,
  ShieldCheck,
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
    description: "Allows Remindo to show reminder alerts and notifications so you can see when a scheduled reminder is due.",
    purpose: "Used to display reminder notifications on your device.",
    Icon: Bell,
    action: () => RequiredPermissionsStore.requestNotifications(),
    actionLabel: "Allow notifications",
  },
  {
    id: "exactAlarms" as const,
    title: "Alarms & reminders",
    description: "Allows Remindo to schedule reminders at the exact times you choose, rather than relying on delayed background updates.",
    purpose: "Needed for time-accurate reminder scheduling.",
    Icon: Clock3,
    action: () => RequiredPermissionsStore.openExactAlarmSettings(),
    actionLabel: "Open alarm settings",
  },
  {
    id: "phoneState" as const,
    title: "Phone status",
    description: "Android requires this access for Remindo to check whether its reminder-calling account is enabled.",
    purpose: "Used only for that calling-account availability check. Remindo does not use this permission to read your call history or contacts.",
    Icon: Phone,
    action: () => RequiredPermissionsStore.requestPhoneStatePermission(),
    actionLabel: "Allow phone status",
  },
  {
    id: "callingAccount" as const,
    title: "Reminder calling account",
    description: "Lets Android present a scheduled Remindo reminder using the system incoming-call interface.",
    purpose: "Required for Remindo's reminder-call experience. This is enabled from Android Calling Accounts settings.",
    Icon: PhoneCall,
    action: () => RequiredPermissionsStore.openCallingAccountSetup(),
    actionLabel: "Open calling account settings",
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

  const grantedCount = permissionItems.filter((item) => status[item.id]).length;

  return (
    <main className="min-h-screen w-full bg-black px-5 pb-28 pt-[calc(env(safe-area-inset-top)+12px)] text-white">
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

      <section className="mx-auto mt-7 w-full max-w-[560px]">
        <div className="mb-5 rounded-[20px] border border-[#343437] bg-[#1C1C1E] p-4">
          <div className="flex items-center gap-3">
            <ShieldCheck className="h-6 w-6 shrink-0 text-[#E3CEAE]" />
            <div className="min-w-0 flex-1">
              <h2 className="text-[16px] font-semibold">Permission overview</h2>
              <p className="mt-1 text-[13px] leading-5 text-[#A4A4A8]">
                {grantedCount} of 4 required items are enabled on this device.
              </p>
            </div>
            <span className="text-[13px] font-semibold tabular-nums text-[#E3CEAE]">{grantedCount}/4</span>
          </div>
          <div className="mt-4 flex gap-2">
            {permissionItems.map((item) => (
              <div key={item.id} className={`h-1.5 flex-1 rounded-full ${status[item.id] ? "bg-[#6DB88A]" : "bg-[#48484C]"}`} />
            ))}
          </div>
        </div>

        <div className="space-y-3">
          {permissionItems.map((item, index) => {
            const granted = status[item.id];
            const Icon = item.Icon;
            return (
              <article key={item.id} className="overflow-hidden rounded-[20px] border border-[#343437] bg-[#1C1C1E]">
                <div className="flex items-start gap-3 p-4">
                  <div className="flex h-11 w-11 shrink-0 items-center justify-center rounded-full bg-[#303034] text-[#E3CEAE]">
                    <Icon className="h-5 w-5" />
                  </div>
                  <div className="min-w-0 flex-1">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <h3 className="text-[16px] font-semibold">{index + 1}. {item.title}</h3>
                      <span className={`inline-flex items-center gap-1 text-[12px] font-semibold ${granted ? "text-[#8BD0A3]" : "text-[#E3CEAE]"}`}>
                        {granted ? <CheckCircle2 className="h-4 w-4" /> : null}
                        {granted ? "Enabled" : "Not enabled"}
                      </span>
                    </div>
                    <p className="mt-2 text-[13px] leading-5 text-[#C1C1C6]">{item.description}</p>
                    <div className="mt-3 rounded-[13px] bg-[#29292C] px-3 py-2.5">
                      <p className="text-[12px] font-semibold text-[#E3CEAE]">Why Remindo needs it</p>
                      <p className="mt-1 text-[12px] leading-5 text-[#B8B8BD]">{item.purpose}</p>
                    </div>
                    <button
                      type="button"
                      onClick={item.action}
                      className="mt-3 inline-flex min-h-10 items-center gap-2 rounded-full bg-[#E3CEAE] px-4 text-[13px] font-semibold text-[#362013] hover:opacity-90 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-white"
                    >
                      {granted ? "Manage setting" : item.actionLabel}
                      <ChevronRight className="h-4 w-4" />
                    </button>
                  </div>
                </div>
              </article>
            );
          })}
        </div>
        <p className="mt-5 px-1 text-[12px] leading-5 text-[#85858B]">
          You can review or change these permissions in Android settings at any time. If you turn one off, the related Remindo feature may not work as expected.
        </p>
      </section>
    </main>
  );
}
