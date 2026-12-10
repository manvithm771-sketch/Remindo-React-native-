import { ArrowLeft } from "lucide-react";

interface PrivacyPolicyViewProps {
  onBack: () => void;
}

export function PrivacyPolicyView({ onBack }: PrivacyPolicyViewProps) {
  return (
    <main className="privacy-policy-universe-dust-bg min-h-screen w-full bg-black px-5 pb-8 pt-[calc(env(safe-area-inset-top)+0px)] text-white">
      <header className="relative z-10 -top-3 flex min-h-12 items-center justify-center">
        <button
          type="button"
          onClick={onBack}
          aria-label="Back to Settings"
          className="absolute left-0 flex h-10 w-10 items-center justify-center rounded-full text-white hover:bg-[#242426] focus-visible:outline-2 focus-visible:outline-white"
        >
          <ArrowLeft className="h-6 w-6" />
        </button>
        <h1 className="text-center text-[25px] font-semibold tracking-tight">
          Privacy &amp; Policy
        </h1>
      </header>

      <article className="mx-auto mt-8 w-full max-w-[620px] overflow-hidden rounded-[30px] border border-black/20 bg-gradient-to-br from-[#ff443e] via-[#ff3932] to-[#ff4038] px-6 pb-8 pt-8 text-[#080807] shadow-[8px_13px_28px_rgba(0,0,0,0.55)] sm:rounded-[36px] sm:px-10 sm:pb-10 sm:pt-10">

        <div className="space-y-6 text-[15px] font-medium leading-[1.65] sm:text-base">
          <p>
            Remindo is a personal productivity application designed to help
            users manage reminders, To-do lists, automated reminders, and more...
          </p>

          <p>
            Your privacy matters to us. This Privacy Policy explains what
            information Remindo uses, how that information is handled, why
            certain Android permissions are required, and what choices you have
            regarding your information.
          </p>

          <p>
            By using Remindo, you acknowledge the practices described in this
            Privacy Policy.
          </p>

          <section>
            <h2 className="mb-2 text-xl font-extrabold tracking-tight sm:text-2xl">
              Location Information
            </h2>
            <p>
              Remindo may access your device&apos;s location only when the app
              starts. Location information is used to identify your district
              and provide relevant weather information through the Weather
              Report feature.
            </p>
            <p className="mt-3">
              Remindo does not require continuous location access. When Remindo
              starts, it gets your device&apos;s location once; it does not
              continuously ask for or track your location.
            </p>
          </section>

          <section>
            <h2 className="mb-2 text-xl font-extrabold tracking-tight sm:text-2xl">
              Dropbuy
            </h2>
            <p>
              When you use Dropbuy, you may provide product links and target
              prices for price tracking.
            </p>
            <p className="mt-3">
              Product information is stored locally on your device.
            </p>
          </section>

          <section>
            <h2 className="mb-2 text-xl font-extrabold tracking-tight sm:text-2xl">
              Data Storage and Security
            </h2>
            <p>
              Remindo is designed to keep application information locally on
              your device.
            </p>
            <p className="mt-3">
              However, no digital storage system can be guaranteed to be
              completely secure.
            </p>
            <p className="mt-3">
              We do not sell your information because your data is stored
              locally on your device.
            </p>
          </section>

          <section>
            <h2 className="mb-2 text-xl font-extrabold tracking-tight sm:text-2xl">
              External Websites and Services
            </h2>
            <p>
              Remindo may allow you to interact with external websites and
              services, including shopping websites through Dropbuy, to collect
              product prices and images.
            </p>
          </section>

          <section>
            <h2 className="mb-2 text-xl font-extrabold tracking-tight sm:text-2xl">
              Contact Us
            </h2>
            <p>
              If you have questions, concerns, or requests regarding this
              Privacy Policy or the handling of your information, please
              contact us through the official contact details provided within
              the Remindo application.
            </p>
            <p className="mt-3">
              Go to the <strong>Feature Request &amp; Issues</strong> page, then
              tap <strong>Issues</strong> or <strong>Feature request &amp;
              feedback</strong> to contact us.
            </p>
          </section>
        </div>

        <div className="mt-9 border-t border-black/25 pt-5">
          <p className="text-base font-medium tracking-tight sm:text-lg">
            Thank you for using
          </p>
          <svg
            className="mt-1 h-auto w-[min(100%,280px)] text-black"
            viewBox="0 0 430 170"
            role="img"
            aria-label="Remindo handwritten signature"
            xmlns="http://www.w3.org/2000/svg"
            fill="none"
          >
            <g
              stroke="currentColor"
              strokeWidth="4.2"
              strokeLinecap="round"
              strokeLinejoin="round"
            >
              <path d="M48 100 C26 91 18 72 22 49 C26 22 39 10 66 10 C91 10 105 18 105 38 C105 58 88 81 69 94 C60 100 52 103 43 103" />
              <path d="M49 34 C50 68 50 111 51 151" />
              <path d="M51 103 C75 99 91 112 101 139 L112 158" />
              <path d="M108 145 C116 133 125 126 132 130 C137 134 130 145 120 146 C113 147 108 143 108 138" />
              <path d="M132 145 C143 147 153 148 161 143 C168 138 166 125 176 125 C185 125 187 140 195 140 C202 140 204 132 209 130" />
              <path d="M211 129 C211 138 211 145 217 146 C224 147 228 139 228 131" />
              <path d="M228 119 C228 127 229 139 236 144 C244 149 252 143 259 137" />
              <path d="M260 130 C255 139 258 147 267 147 C277 147 283 138 282 130 C281 122 271 120 265 126 C260 131 260 139 264 144" />
              <path d="M282 130 C290 136 296 145 305 145 C314 145 319 135 319 121 L319 75" />
              <path d="M319 121 C319 138 315 151 304 151 C295 151 290 144 288 137" />
              <path d="M320 139 C328 146 339 148 349 144 C359 140 364 130 359 123 C354 116 342 119 337 127 C331 136 338 145 349 145" />
              <path d="M120 160 C190 166 286 165 420 158" />
            </g>
            <g fill="currentColor">
              <circle cx="228" cy="105" r="3.5" />
              <circle cx="379" cy="143" r="2.8" />
              <circle cx="394" cy="143" r="2.8" />
            </g>
          </svg>
        </div>
      </article>
    </main>
  );
}
