import { useState } from "react";
import { ArrowLeft, ChevronDown, ChevronUp, Mic } from "lucide-react";

interface SettingsInfoViewProps {
  page: "voice" | "faq";
  onBack: () => void;
}

const faqs = [
  {
    question: "How do I create a reminder?",
    answer: "Open the Reminder page, tap the + button, enter your reminder title and what you Remind, select the date and time, and save your reminder.",
  },
  {
    question: "How do I edit or delete an existing reminder?",
    answer: "Open your Reminder list and select the reminder you want to manage. Swipe to edit or delete the reminder, as required.",
  },
  {
    question: "How do I create a To-do task?",
    answer: "Open the To-do page, tap the + button, enter your task details, select a date and optional time, and save your task.",
  },
  {
    question: "What is Automation in Remindo?",
    answer: "Automation helps you manage scheduled activities through features such as Tablets, Auto Reminder, Hydration, Weather Report and Dropbuy. Once you set it up, Remindo reminds you automatically every day.",
  },
  {
    question: "How do I set an Automation Reminder?",
    answer: "Open the Automation page, select the automation you want, tap the Add button on that page, fill in the details and tap Add. Your Automation Reminder will be added.",
  },
  {
    question: "What is Dropbuy, and how does it work?",
    answer: "Dropbuy helps you buy products at your target prices. Add a supported shopping product link, review the detected product information, set your target price and choose a price-checking interval. Remindo can notify you when the target-price condition is met.",
  },
  {
    question: "What happens if I clear Remindo's app data or uninstall the app?",
    answer: "Remindo stores your information locally on your device. If you clear the app data or uninstall Remindo, your locally stored reminders, To-do tasks, and other app information may be permanently deleted. Make sure you understand this before clearing app data or uninstalling the app.",
  },
  {
    question: "What should I do if Remindo is not reminding me?",
    answer: "Check whether Remindo has permission to send notifications and schedule alarms and reminders. Also, make sure your device settings are not restricting Remindo from running in the background.",
  },
];

export function SettingsInfoView({ page, onBack }: SettingsInfoViewProps) {
  const [expandedFaq, setExpandedFaq] = useState<number | null>(0);

  return (
    <main className="settings-universe-dust-bg min-h-screen w-full bg-black px-5 pb-28 pt-[calc(env(safe-area-inset-top)+0px)] text-white">
      <header className="relative -top-3 flex min-h-12 items-center justify-center">
        <button
          type="button"
          onClick={onBack}
          aria-label="Back to Settings"
          className="absolute left-0 flex h-10 w-10 items-center justify-center rounded-full text-white hover:bg-[#242426] focus-visible:outline-2 focus-visible:outline-white"
        >
          <ArrowLeft className="h-6 w-6" />
        </button>
        <h1 className="text-center text-[25px] font-semibold tracking-tight">
          {page === "voice" ? "Voice" : "FAQ"}
        </h1>
      </header>

      {page === "voice" ? (
        <section className="relative -top-3 mx-auto mt-24 flex max-w-[420px] flex-col items-center text-center">
          <div className="flex h-24 w-24 items-center justify-center rounded-full bg-[#242426] text-[#E3CEAE]">
            <Mic className="h-11 w-11" strokeWidth={1.7} />
          </div>
          <h2 className="mt-8 text-[26px] font-semibold">Coming Soon</h2>
          <p className="mt-3 max-w-[300px] text-[16px] leading-7 text-[#A4A4A8]">
            Voice settings are not available yet. This feature will be introduced in a future update.
          </p>
        </section>
      ) : (
        <section className="relative -top-3 mx-auto mt-8 w-full max-w-[560px]" aria-label="Eight frequently asked questions">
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
