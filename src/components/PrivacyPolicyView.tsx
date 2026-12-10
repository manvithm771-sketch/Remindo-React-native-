import { ArrowLeft } from "lucide-react";

interface PrivacyPolicyViewProps {
  onBack: () => void;
}

export function PrivacyPolicyView({ onBack }: PrivacyPolicyViewProps) {
  return (
    <main className="privacy-policy-universe-dust-bg relative min-h-screen w-full bg-black px-3 pb-8 pt-[calc(env(safe-area-inset-top)+0px)]">
      <button
        type="button"
        onClick={onBack}
        aria-label="Back to Settings"
        className="absolute left-4 top-[calc(env(safe-area-inset-top)+4px)] z-10 flex h-8 w-8 items-center justify-center rounded-full bg-black/70 text-white"
      >
        <ArrowLeft className="h-5 w-5" />
      </button>

      <img
        src="./assets/aistudio/privacy-policy-card.svg"
        alt="Remindo Privacy Policy introduction card"
        className="mx-auto block h-auto w-full max-w-[620px]"
      />
    </main>
  );
}
