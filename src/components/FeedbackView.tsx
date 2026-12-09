import { ArrowLeft, Lightbulb, MessageSquareWarning } from "lucide-react";

interface FeedbackViewProps {
  onBack: () => void;
  onToast: (message: string) => void;
}

const WHATSAPP_NUMBER = "916366381703";

export function FeedbackView({ onBack }: FeedbackViewProps) {
  const featureMessage = encodeURIComponent("Feature request & feedback: ");
  const issueMessage = encodeURIComponent("Issue: ");

  return (
    <main className="black-universe-dust-bg relative -top-2 min-h-screen w-full bg-black px-5 pb-28 pt-[calc(env(safe-area-inset-top)+12px)] text-white">
      <header className="relative flex min-h-12 items-center justify-center">
        <button
          type="button"
          onClick={onBack}
          aria-label="Back to Settings"
          className="absolute left-0 flex h-10 w-10 items-center justify-center rounded-full text-white hover:bg-[#242426]"
        >
          <ArrowLeft className="h-6 w-6" />
        </button>
        <h1 className="text-center text-[24px] font-semibold tracking-tight">Feedback & Issues</h1>
      </header>

      <section className="mx-auto mt-8 grid w-full max-w-[560px] grid-cols-1 gap-3">
        <a
          href={`https://wa.me/${WHATSAPP_NUMBER}?text=${featureMessage}`}
          target="_blank"
          rel="noopener noreferrer"
          className="flex min-h-[112px] items-center gap-4 rounded-[20px] border border-[#343437] bg-[#1C1C1E] p-5 text-left hover:bg-[#252527] focus-visible:outline-2 focus-visible:outline-[#E3CEAE]"
        >
          <Lightbulb className="h-7 w-7 shrink-0 text-[#E3CEAE]" />
          <span className="text-[16px] font-semibold">Feature request & feedback</span>
        </a>

        <a
          href={`https://wa.me/${WHATSAPP_NUMBER}?text=${issueMessage}`}
          target="_blank"
          rel="noopener noreferrer"
          className="flex min-h-[112px] items-center gap-4 rounded-[20px] border border-[#343437] bg-[#1C1C1E] p-5 text-left hover:bg-[#252527] focus-visible:outline-2 focus-visible:outline-[#E3CEAE]"
        >
          <MessageSquareWarning className="h-7 w-7 shrink-0 text-[#E3CEAE]" />
          <span className="text-[16px] font-semibold">Issues</span>
        </a>
      </section>
    </main>
  );
}
