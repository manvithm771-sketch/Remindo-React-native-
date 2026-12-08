import { CircleHelp, ChevronRight, LockKeyhole, Mic } from "lucide-react";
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
        <div className="h-[132px] w-[132px] overflow-hidden rounded-full bg-[#12B8D6] shadow-[0_8px_28px_rgba(0,0,0,0.25)]">
          <svg viewBox="0 0 160 160" role="img" aria-label="Illustrated profile avatar" className="h-full w-full">
            <circle cx="80" cy="80" r="80" fill="#12B8D6" />
            <path d="M20 160c8-34 29-49 60-49s52 15 60 49" fill="#F4C400" />
            <path d="M49 73c-5-25 6-48 31-51 27-3 40 18 34 51l-7 25H56z" fill="#E8A77F" />
            <path d="M51 72c-8-20-1-46 19-55 19-9 44-2 52 18 4 10 3 23 0 36-3-20-15-32-34-34-17-2-29 8-37 35" fill="#E9B38E" />
            <path d="M47 76c-5-7-11-5-10 5 1 8 6 14 12 13M113 76c5-7 11-5 10 5-1 8-6 14-12 13" fill="#E8A77F" />
            <path d="M55 92c3 23 15 34 25 34s23-11 26-34l-3-15H58z" fill="#F0B58E" />
            <path d="M50 89c3 19 14 34 30 37 18 3 31-15 34-36-5 7-12 10-20 9-7 0-12-4-15-8-5 5-12 8-20 7-4 0-7-3-9-9" fill="#593326" />
            <path d="M57 65c6-5 14-5 20-1M87 64c7-5 15-4 20 1" fill="none" stroke="#75442F" strokeWidth="3" strokeLinecap="round" />
            <ellipse cx="68" cy="77" rx="3" ry="4" fill="#33251F" />
            <ellipse cx="96" cy="77" rx="3" ry="4" fill="#33251F" />
            <path d="M79 79l-3 14 7 2" fill="none" stroke="#C77D61" strokeWidth="2.5" strokeLinecap="round" />
            <path d="M70 101c7 5 16 5 23-1" fill="none" stroke="#8D3D31" strokeWidth="3" strokeLinecap="round" />
            <path d="M50 71c7-7 17-8 26-4M86 67c9-5 18-3 24 3" fill="none" stroke="#292522" strokeWidth="3" strokeLinecap="round" />
            <g fill="none" stroke="#292522" strokeWidth="3">
              <rect x="54" y="68" width="27" height="21" rx="8" />
              <rect x="84" y="68" width="27" height="21" rx="8" />
              <path d="M81 77h3M54 75l-6-2M111 75l6-2" />
            </g>
          </svg>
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
