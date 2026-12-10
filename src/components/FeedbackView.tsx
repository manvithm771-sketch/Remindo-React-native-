import { ArrowLeft, Lightbulb, MessageSquareWarning } from "lucide-react";

interface FeedbackViewProps {
  onBack: () => void;
  onToast: (message: string) => void;
}

const WHATSAPP_NUMBER = "916366381703";

export function FeedbackView({ onBack }: FeedbackViewProps) {
  const featureMessage = encodeURIComponent("Hello Remindo Team, I have a feature request.");
  const issueMessage = encodeURIComponent("Hello Remindo Team, I found an issue in the Remindo app.");

  return (
    <main className="settings-universe-dust-bg min-h-screen w-full bg-black px-5 pb-28 pt-[calc(env(safe-area-inset-top)+0px)] text-white">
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

      <section className="mx-auto mt-5 grid w-full max-w-[560px] grid-cols-1 gap-5">
        <a
          href={`https://wa.me/${WHATSAPP_NUMBER}?text=${featureMessage}`}
          target="_blank"
          rel="noopener noreferrer"
          className="permission-reference-card permission-card-green block text-left transition-opacity hover:opacity-95 focus-visible:outline-2 focus-visible:outline-[#E8E3D2]"
        >
          <div className="permission-reference-icon">
            <Lightbulb className="h-6 w-6" strokeWidth={1.8} />
          </div>
          <h2 className="mt-3 text-[17px] font-extrabold leading-tight">Feature request & feedback</h2>
        </a>

        <a
          href={`https://wa.me/${WHATSAPP_NUMBER}?text=${issueMessage}`}
          target="_blank"
          rel="noopener noreferrer"
          className="permission-reference-card permission-card-red block text-left transition-opacity hover:opacity-95 focus-visible:outline-2 focus-visible:outline-[#E8E3D2]"
        >
          <div className="permission-reference-icon">
            <MessageSquareWarning className="h-6 w-6" strokeWidth={1.8} />
          </div>
          <h2 className="mt-3 text-[17px] font-extrabold leading-tight">Issues</h2>
        </a>
      </section>
    </main>
  );
}
