import { CircleHelp, ChevronRight, LockKeyhole, Mic, UserRound } from "lucide-react";
import type { UserAccount } from "../types/reminder";

interface SettingsViewProps {
  userAccount: UserAccount;
}

export function SettingsView({ userAccount }: SettingsViewProps) {
  const displayName = userAccount.firstName.trim() || "Remindo user";
  const initials = displayName
    .split(/\s+/)
    .filter(Boolean)
    .slice(0, 2)
    .map((part) => part[0]?.toUpperCase())
    .join("");

  const rows = [
    { label: "Voice", Icon: Mic },
    { label: "FAQ", Icon: CircleHelp },
    { label: "User policy", Icon: LockKeyhole },
  ];

  return (
    <main className="min-h-screen w-full bg-black px-4 pb-10 pt-[calc(env(safe-area-inset-top)+54px)] text-white">
      <h1 className="text-center text-[22px] font-semibold tracking-tight">Settings</h1>

      <section className="mt-[88px] flex flex-col items-center text-center" aria-label="User profile">
        <div className="flex h-[132px] w-[132px] items-center justify-center overflow-hidden rounded-full bg-[#12B8D6] text-white shadow-[0_8px_28px_rgba(0,0,0,0.25)]">
          <UserRound className="h-[76px] w-[76px] opacity-95" strokeWidth={1.25} />
          <span className="sr-only">{initials}</span>
        </div>
        <h2 className="mt-6 max-w-full truncate text-[25px] font-semibold tracking-tight">
          {displayName}
        </h2>
        <p className="mt-1 max-w-full truncate text-[17px] text-[#A4A4A8]">
          {userAccount.email}
        </p>
      </section>

      <section
        className="mt-[54px] overflow-hidden rounded-[25px] border border-[#343437] bg-[#1C1C1E]"
        aria-label="Settings options"
      >
        {rows.map(({ label, Icon }, index) => (
          <div
            key={label}
            className={`flex min-h-[64px] items-center justify-between px-5 ${index < rows.length - 1 ? "border-b border-[#39393C]" : ""}`}
          >
            <div className="flex items-center gap-3.5">
              <Icon className="h-[23px] w-[23px] shrink-0 text-[#D7D7DB]" strokeWidth={1.8} />
              <span className="text-[17px] font-medium tracking-tight text-[#F4F4F5]">
                {label}
              </span>
            </div>
            <ChevronRight className="h-[23px] w-[23px] shrink-0 text-[#D7D7DB]" strokeWidth={1.8} />
          </div>
        ))}
      </section>
    </main>
  );
}
