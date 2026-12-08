import { useState } from "react";
import { ArrowLeft, Lightbulb, MessageSquareWarning, Copy, Check } from "lucide-react";

interface FeedbackViewProps {
  onBack: () => void;
  onToast: (message: string) => void;
}

export function FeedbackView({ onBack, onToast }: FeedbackViewProps) {
  const [type, setType] = useState<"feature" | "issue">("feature");
  const [message, setMessage] = useState("");
  const [copied, setCopied] = useState(false);

  const copyFeedback = async () => {
    const trimmed = message.trim();
    if (!trimmed) {
      onToast(type === "feature" ? "Please describe your feature idea." : "Please describe the issue.");
      return;
    }
    const heading = type === "feature" ? "Feature Request" : "Issue Report";
    const payload = `Remindo - ${heading}\n\n${trimmed}`;
    try {
      await navigator.clipboard.writeText(payload);
      setCopied(true);
      onToast("Feedback copied. You can share it with the Remindo team.");
    } catch {
      onToast("Unable to copy feedback on this device.");
    }
  };

  return (
    <main className="min-h-screen w-full bg-black px-5 pb-28 pt-[calc(env(safe-area-inset-top)+12px)] text-white">
      <header className="relative flex min-h-12 items-center justify-center">
        <button type="button" onClick={onBack} aria-label="Back to Settings" className="absolute left-0 flex h-10 w-10 items-center justify-center rounded-full text-white hover:bg-[#242426]">
          <ArrowLeft className="h-6 w-6" />
        </button>
        <h1 className="text-center text-[24px] font-semibold tracking-tight">Feedback & Issues</h1>
      </header>

      <section className="mx-auto mt-8 w-full max-w-[560px]">
        <p className="mb-5 text-[14px] leading-6 text-[#A4A4A8]">Help us improve Remindo. Share an idea for a new feature or tell us about something that isn't working correctly.</p>
        <div className="grid grid-cols-2 gap-3">
          <button type="button" onClick={() => { setType("feature"); setCopied(false); }} aria-pressed={type === "feature"} className={`flex min-h-[112px] flex-col items-start justify-center gap-3 rounded-[20px] border p-4 text-left ${type === "feature" ? "border-[#E3CEAE] bg-[#30291F]" : "border-[#343437] bg-[#1C1C1E]"}`}>
            <Lightbulb className={`h-6 w-6 ${type === "feature" ? "text-[#E3CEAE]" : "text-[#B8B8BD]"}`} />
            <span className="text-[15px] font-semibold">Feature Request</span>
          </button>
          <button type="button" onClick={() => { setType("issue"); setCopied(false); }} aria-pressed={type === "issue"} className={`flex min-h-[112px] flex-col items-start justify-center gap-3 rounded-[20px] border p-4 text-left ${type === "issue" ? "border-[#E3CEAE] bg-[#30291F]" : "border-[#343437] bg-[#1C1C1E]"}`}>
            <MessageSquareWarning className={`h-6 w-6 ${type === "issue" ? "text-[#E3CEAE]" : "text-[#B8B8BD]"}`} />
            <span className="text-[15px] font-semibold">Report an Issue</span>
          </button>
        </div>

        <div className="mt-6 rounded-[22px] border border-[#343437] bg-[#1C1C1E] p-4">
          <label htmlFor="feedback-message" className="block text-[15px] font-semibold">
            {type === "feature" ? "Describe your idea" : "Describe the issue"}
          </label>
          <p className="mt-1 text-[13px] leading-5 text-[#A4A4A8]">
            {type === "feature" ? "What would you like Remindo to do? Explain how it would help you." : "What happened, and which part of Remindo were you using?"}
          </p>
          <textarea id="feedback-message" value={message} onChange={(event) => { setMessage(event.target.value); setCopied(false); }} rows={7} maxLength={2000} placeholder={type === "feature" ? "I would like Remindo to..." : "I noticed that..."} className="mt-4 w-full resize-y rounded-[15px] border border-[#414145] bg-[#111113] p-3 text-[14px] leading-6 text-white outline-none placeholder:text-[#77777D] focus:border-[#E3CEAE]" />
          <div className="mt-2 text-right text-[12px] text-[#85858B]">{message.length}/2000</div>
          <button type="button" onClick={copyFeedback} className="mt-4 flex min-h-12 w-full items-center justify-center gap-2 rounded-full bg-[#E3CEAE] px-5 text-[14px] font-semibold text-[#362013] hover:opacity-90">
            {copied ? <Check className="h-4 w-4" /> : <Copy className="h-4 w-4" />}
            {copied ? "Copied" : "Copy feedback"}
          </button>
          <p className="mt-3 text-[12px] leading-5 text-[#85858B]">This copies your message so you can send it to the Remindo team. In-app submission is not connected yet.</p>
        </div>
      </section>
    </main>
  );
}
