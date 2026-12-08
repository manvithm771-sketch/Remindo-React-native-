import { useState } from "react";
import { ArrowLeft, ChevronDown, ChevronUp, Mic } from "lucide-react";

interface SettingsInfoViewProps {
  page: "voice" | "faq";
  onBack: () => void;
}

const faqs = [
  {
    question: "How do I create a reminder?",
    answer: "Open the Reminder tab, choose Add Reminder, enter a title and time, select the repeat option you need, and save it.",
  },
  {
    question: "How do daily automations work?",
    answer: "Open Automation and choose the automation you want to set up. Configure its details and time, then save it. Enabled daily automations run on their configured schedule.",
  },
  {
    question: "How do I set a tablet reminder?",
    answer: "Open Automation, select Tablets, enter the tablet details and the relevant meal timing, choose the reminder time, and save.",
  },
  {
    question: "How do I set an Auto Reminder?",
    answer: "Open Automation, select Auto Reminder, add the task you want to remember, set its time, and save the daily reminder.",
  },
  {
    question: "How do I set a hydration reminder?",
    answer: "Open Automation, select Hydration, configure the hydration reminder details and schedule, then save it.",
  },
  {
    question: "How do I set up the weather report?",
    answer: "Open Automation and choose the weather option. Set the location and schedule for the weather report, then save your settings.",
  },
  {
    question: "How can I change my name, email, or profile photo?",
    answer: "Open Settings and tap the pencil icon beside your profile name. Update your name or email, choose Edit Photo to select a picture, and save your changes.",
  },
];

export function SettingsInfoView({ page, onBack }: SettingsInfoViewProps) {
  const [expandedFaq, setExpandedFaq] = useState<number | null>(0);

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
        <h1 className="text-center text-[25px] font-semibold tracking-tight">
          {page === "voice" ? "Voice" : "Frequently Asked Questions"}
        </h1>
      </header>

      {page === "voice" ? (
        <section className="mx-auto mt-24 flex max-w-[420px] flex-col items-center text-center">
          <div className="flex h-24 w-24 items-center justify-center rounded-full bg-[#242426] text-[#E3CEAE]">
            <Mic className="h-11 w-11" strokeWidth={1.7} />
          </div>
          <h2 className="mt-8 text-[26px] font-semibold">Coming Soon</h2>
          <p className="mt-3 max-w-[300px] text-[16px] leading-7 text-[#A4A4A8]">
            Voice settings are not available yet. This feature will be introduced in a future update.
          </p>
        </section>
      ) : (
        <section className="mx-auto mt-8 w-full max-w-[560px]" aria-label="Seven frequently asked questions">
          <p className="mb-5 text-[14px] text-[#A4A4A8]">Find answers to common questions about Remindo.</p>
          <div className="overflow-hidden rounded-[22px] border border-[#343437] bg-[#1C1C1E]">
            {faqs.map((faq, index) => {
              const expanded = expandedFaq === index;
              return (
                <article key={faq.question} className={index < faqs.length - 1 ? "border-b border-[#39393C]" : ""}>
                  <button
                    type="button"
                    aria-expanded={expanded}
                    onClick={() => setExpandedFaq(expanded ? null : index)}
                    className="flex min-h-[66px] w-full items-center justify-between gap-4 px-5 py-4 text-left hover:bg-[#262629] focus-visible:outline-2 focus-visible:outline-inset focus-visible:outline-white"
                  >
                    <span className="flex items-start gap-3">
                      <span className="mt-0.5 text-[14px] font-semibold text-[#E3CEAE]">{String(index + 1).padStart(2, "0")}</span>
                      <span className="text-[16px] font-medium leading-6 text-[#F4F4F5]">{faq.question}</span>
                    </span>
                    {expanded ? <ChevronUp className="h-5 w-5 shrink-0 text-[#D7D7DB]" /> : <ChevronDown className="h-5 w-5 shrink-0 text-[#D7D7DB]" />}
                  </button>
                  {expanded && (
                    <p className="px-12 pb-5 pr-6 text-[14px] leading-6 text-[#B8B8BD]">{faq.answer}</p>
                  )}
                </article>
              );
            })}
          </div>
        </section>
      )}
    </main>
  );
}
