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

      <article className="mx-auto mt-3 w-full max-w-[620px] overflow-hidden rounded-[30px] border border-black/20 bg-gradient-to-br from-[#ff443e] via-[#ff3932] to-[#ff4038] px-6 pb-8 pt-12 text-[#080807] shadow-[8px_13px_28px_rgba(0,0,0,0.55)] sm:rounded-[36px] sm:px-10 sm:pb-10 sm:pt-14">
        <header className="mb-9">
          <p className="mb-8 text-[11px] font-extrabold tracking-[0.22em] sm:text-xs">
            REMINDO <span className="px-1">·</span> PRIVACY POLICY
          </p>
          <h1 className="text-[clamp(2.5rem,9vw,4.8rem)] font-black leading-[0.9] tracking-[-0.075em]">
            PRIVACY &amp;
            <br />
            POLICY
          </h1>
        </header>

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

        <p className="mt-9 border-t border-black/25 pt-5 text-base font-black tracking-tight sm:text-lg">
          Thank you for using Remindo.
        </p>
      </article>
    </main>
  );
}
