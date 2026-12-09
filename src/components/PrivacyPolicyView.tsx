import { ArrowLeft, ShieldCheck, MapPin, Database, Share2, Shield, RefreshCw, Mail } from "lucide-react";

interface PrivacyPolicyViewProps {
  onBack: () => void;
}

const sections = [
  {
    number: "01",
    title: "Location Information",
    Icon: MapPin,
    paragraphs: [
      "Device location when you choose to use automatic location detection.",
      "Location information may be used to identify your district and provide relevant weather information.",
      "You can deny or revoke location permission through Android settings. Without location access, you may need to enter your district manually.",
    ],
  },
  {
    number: "02",
    title: "Data Storage",
    Icon: Database,
    paragraphs: [
      "Remindo stores application data locally on your device rather than on a Remindo-operated cloud server.",
      "Your reminders and locally stored application information remain on your device. The Remindo developer cannot directly access or view this locally stored data.",
    ],
  },
  {
    number: "03",
    title: "Data Sharing",
    Icon: Share2,
    paragraphs: [
      "Remindo does not sell users' personal information.",
      "Reminders and other information stored locally on your device are not shared with the Remindo developer. The developer cannot access this local information through the app's storage.",
    ],
  },
  {
    number: "04",
    title: "Security",
    Icon: Shield,
    paragraphs: [
      "We take reasonable measures to protect information handled by Remindo. However, no electronic storage or data transmission method can be guaranteed to be completely secure.",
      "Users should keep their devices protected and avoid sharing sensitive personal information unnecessarily.",
    ],
  },
  {
    number: "05",
    title: "Changes to This Privacy Policy",
    Icon: RefreshCw,
    paragraphs: [
      "We may update this Privacy Policy when Remindo's features, data practices or legal requirements change.",
      "The updated policy will display a revised Last Updated date.",
    ],
  },
  {
    number: "06",
    title: "Contact Us",
    Icon: Mail,
    paragraphs: [
      "For privacy questions, concerns or requests concerning your personal information, contact the Remindo developer through the official contact details provided in the application or on its official website.",
    ],
  },
];

export function PrivacyPolicyView({ onBack }: PrivacyPolicyViewProps) {
  return (
    <main className="black-universe-dust-bg relative -top-10 min-h-screen w-full bg-black px-5 pb-28 pt-[calc(env(safe-area-inset-top)+12px)] text-white">
      <header className="relative flex min-h-12 items-center justify-center">
        <button
          type="button"
          onClick={onBack}
          aria-label="Back to Settings"
          className="absolute left-0 flex h-10 w-10 items-center justify-center rounded-full text-white transition-colors hover:bg-[#242426] focus-visible:outline-2 focus-visible:outline-white"
        >
          <ArrowLeft className="h-6 w-6" />
        </button>
        <h1 className="text-center text-[24px] font-semibold tracking-tight">Privacy Policy</h1>
      </header>

      <section className="mx-auto mt-7 w-full max-w-[620px]">
        <div className="rounded-[24px] border border-[#39393C] bg-[#1C1C1E] p-5">
          <div className="flex items-center gap-3">
            <div className="flex h-12 w-12 shrink-0 items-center justify-center rounded-2xl bg-[#E3CEAE] text-[#30251A]">
              <ShieldCheck className="h-6 w-6" strokeWidth={1.8} />
            </div>
            <div>
              <p className="text-[18px] font-semibold tracking-tight">Remindo – Privacy Policy</p>
              <p className="mt-1 text-[13px] text-[#A4A4A8]">Last Updated: 8 December 2026</p>
            </div>
          </div>
          <p className="mt-5 text-[14px] leading-6 text-[#C5C5CA]">
            Remindo is a personal reminder application designed to help users manage their daily activities, including normal reminders, tablet reminders and more.
          </p>
          <p className="mt-3 text-[14px] leading-6 text-[#C5C5CA]">
            By using Remindo, you acknowledge this Privacy Policy.
          </p>
        </div>

        <div className="mt-5 space-y-3">
          {sections.map(({ number, title, Icon, paragraphs }) => (
            <article key={number} className="rounded-[20px] border border-[#343437] bg-[#1C1C1E] px-5 py-5">
              <div className="flex items-center gap-3">
                <span className="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl bg-[#302B24] text-[12px] font-semibold text-[#E3CEAE]">{number}</span>
                <h2 className="flex-1 text-[16px] font-semibold leading-6 text-[#F4F4F5]">{title}</h2>
                <Icon className="h-5 w-5 shrink-0 text-[#E3CEAE]" strokeWidth={1.8} />
              </div>
              <div className="mt-4 space-y-3">
                {paragraphs.map((paragraph) => (
                  <p key={paragraph} className="text-[14px] leading-[1.7] text-[#B8B8BD]">{paragraph}</p>
                ))}
              </div>
            </article>
          ))}
        </div>

        <p className="px-2 pb-3 pt-6 text-center text-[13px] text-[#77777D]">
          Thank you for using Remindo.
        </p>
      </section>
    </main>
  );
}
