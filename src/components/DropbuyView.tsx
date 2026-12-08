import { ChevronLeft, Plus } from "lucide-react";

interface DropbuyViewProps {
  onBack: () => void;
}

export function DropbuyView({ onBack }: DropbuyViewProps) {
  return (
    <div className="flex min-h-screen flex-col text-[#1E2523]" style={{ backgroundColor: "#FADFB6" }}>
      <div className="mx-auto flex w-full max-w-md flex-1 flex-col">
        <header className="relative flex items-center justify-center px-5 pt-6 pb-4">
          <button
            type="button"
            onClick={onBack}
            aria-label="Back"
            className="absolute left-1 flex h-11 w-11 items-center justify-center rounded-xl text-[#2A3330] transition-colors hover:bg-black/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#471700]"
          >
            <ChevronLeft className="h-6 w-6" />
          </button>
          <h1 className="text-[18px] font-semibold tracking-tight text-[#1E2523]">
            Dropbuy
          </h1>
          <button
            type="button"
            aria-label="Add Dropbuy"
            onClick={() => {}}
            className="absolute right-5 flex h-10 w-10 items-center justify-center rounded-full border-2 border-[#471700] bg-[#FEEBCC] text-[#471700] shadow-[2px_2px_0_#471700] transition-transform active:scale-95 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#471700]"
          >
            <Plus className="h-5 w-5" />
          </button>
        </header>
        <main className="flex-1" />
      </div>
    </div>
  );
}
