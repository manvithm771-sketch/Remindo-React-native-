import { useEffect, useState, type FormEvent } from "react";
import type { UserAccount } from "../types/reminder";

const REGISTRATION_ENDPOINT = "https://script.google.com/macros/s/AKfycbxSOQbmxVbQ7jn9YQ4eqiLFXB3bWyGKnA0WJRI_bcpw52sVUTAHqHyHl8BGtBOowgTm/exec";

interface OnboardingAccountViewProps {
  onComplete: (account: Omit<UserAccount, "createdAt">) => void;
}

const ALLOWED_EMAIL_REGEX = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/i;
function validatePhone(value: string): boolean {
  return /^\d{10}$/.test(value);
}

export function OnboardingAccountView({ onComplete }: OnboardingAccountViewProps) {
  const [firstName, setFirstName] = useState("");
  const [phoneNumber, setPhoneNumber] = useState("");
  const [email, setEmail] = useState("");
  const [city, setCity] = useState("");
  const [error, setError] = useState("");

  useEffect(() => {
    const handleCityDetected = (event: Event) => {
      const detail = (event as CustomEvent<{ city?: string }>).detail;
      if (detail?.city) {
        setCity(detail.city);
        setError("");
      }
    };
    const handleCityError = (event: Event) => {
      const detail = (event as CustomEvent<{ message?: string }>).detail;
      if (detail?.message) setError(detail.message);
    };
    window.addEventListener("remindo-city-detected", handleCityDetected);
    window.addEventListener("remindo-city-error", handleCityError);
    return () => {
      window.removeEventListener("remindo-city-detected", handleCityDetected);
      window.removeEventListener("remindo-city-error", handleCityError);
    };
  }, []);

  const [isSubmitting, setIsSubmitting] = useState(false);
  const nameLetterCount = (firstName.match(/\\p{L}/gu) ?? []).length;
  const nameHint = firstName.length > 0 && nameLetterCount < 4
    ? "Minimum 4 letters in name"
    : nameLetterCount > 10
      ? "Maximum 10 letters in name"
      : "";

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const trimmedName = firstName.trim();
    const trimmedPhone = phoneNumber.trim();
    const trimmedEmail = email.trim().toLowerCase();
    const trimmedCity = city.trim();

    const submittedNameLetterCount = (trimmedName.match(/\\p{L}/gu) ?? []).length;
    if (!trimmedName) return setError("Please enter your first name.");
    if (submittedNameLetterCount < 4) return setError("Minimum 4 letters in name.");
    if (submittedNameLetterCount > 10) return setError("Maximum 10 letters in name.");
    if (!validatePhone(trimmedPhone)) return setError("Wrong phone number. Please enter exactly 10 digits.");
    if (!ALLOWED_EMAIL_REGEX.test(trimmedEmail)) return setError("Please enter a valid Gmail or email.com address.");
    if (!trimmedCity) return setError("Please enter your city.");

    setError("");
    setIsSubmitting(true);
    try {
      // Save the account on this phone immediately. Google Sheets is a
      // background registration copy and must never block account creation.
      onComplete({
        firstName: trimmedName,
        phoneNumber: trimmedPhone,
        email: trimmedEmail,
        city: trimmedCity,
      });

      // Apps Script accepts this simple text/plain POST without a CORS preflight.
      // no-cors responses are opaque; send it in the background without waiting.
      void fetch(REGISTRATION_ENDPOINT, {
        method: "POST",
        mode: "no-cors",
        headers: { "Content-Type": "text/plain;charset=UTF-8" },
        body: JSON.stringify({
          name: trimmedName,
          email: trimmedEmail,
          phone: trimmedPhone,
          city: trimmedCity,
        }),
      }).catch(() => {
        // Local account creation has already succeeded; a Sheet/network failure
        // must not prevent the user from entering the app.
      });
    } catch (error) {
      setError(error instanceof Error ? error.message : "Your account could not be saved. Please try again.");
      setIsSubmitting(false);
    }
  };

  const fieldStyle = { left: "3.3%", width: "93.4%", height: "6.5%" };
  const coverStyle = { left: "12.5%", right: "2.5%", top: "13%", bottom: "13%", background: "#FFFFFF" };
  const inputAreaStyle = { left: "12.5%", right: "2.5%", top: 0, bottom: 0 };
  const inputClass = "absolute inset-0 h-full w-full box-border border-0 bg-transparent px-0 py-0 text-[clamp(13px,2.2vh,18px)] leading-normal font-medium text-[#141A5E] focus:outline-none";

  const renderField = (
    top: string,
    label: string,
    type: string,
    value: string,
    onChange: (value: string) => void,
    autoComplete: string,
    inputMode?: "tel" | "email",
  ) => (
    <div className="absolute" style={{ ...fieldStyle, top }}>
      {/* The artwork already contains printed field labels. This white inset clears only that text area,
          preserving the original field shape, icon, shadows, and overall artwork. */}
      <div aria-hidden="true" className="absolute" style={coverStyle} />
      <div className="absolute" style={inputAreaStyle}>
        <input
          aria-label={label}
          type={type}
          inputMode={inputMode}
          autoComplete={autoComplete}
          value={value}
          placeholder={label}
          onClick={() => {
            if (label === "Your City" && !value.trim()) {
              const nativeBridge = (window as Window & { RemindoNative?: { requestCityLocation?: () => boolean } }).RemindoNative;
              if (nativeBridge?.requestCityLocation) nativeBridge.requestCityLocation();
            }
          }}
          onChange={(event) => onChange(label === "Phone Number" ? event.target.value.replace(/\D/g, "") : label === "First Name" ? event.target.value.replace(/[^\p{L}\s]/gu, "") : event.target.value)}
          className={inputClass + " placeholder:text-[#141A5E] placeholder:opacity-100"}
        />
      </div>
    </div>
  );

  return (
    <div className="flex min-h-[100dvh] w-full items-center justify-center overflow-hidden bg-[#F8F9FB]">
      <div
        className="relative h-[100dvh] w-full max-w-[45dvh] shrink-0 overflow-hidden"
        style={{ aspectRatio: "720 / 1600" }}
      >
        <img
          src="./assets/aistudio/Create_account.png"
          alt="Remindo create account"
          draggable={false}
          className="absolute inset-0 h-full w-full select-none object-fill"
        />
        <form onSubmit={handleSubmit} noValidate className="absolute inset-0">
          {renderField("36.5%", "First Name", "text", firstName, setFirstName, "given-name")}
          {nameHint && (
            <p
              aria-live="polite"
              className="absolute left-[13%] right-[5%] top-[42.5%] text-left text-[clamp(10px,1.35vh,12px)] font-semibold text-[#C62828]"
            >
              {nameHint}
            </p>
          )}
          {renderField("45.7%", "Phone Number", "tel", phoneNumber, setPhoneNumber, "tel", "tel")}
          {renderField("55.0%", "Email", "email", email, setEmail, "email", "email")}
          {renderField("64.1%", "Your City", "text", city, setCity, "address-level2")}
          <button
            type="submit"
            disabled={isSubmitting}
            aria-label="Create account"
            className="absolute border-0 bg-transparent"
            style={{ left: "8.5%", top: "73.6%", width: "83%", height: "6.5%" }}
          />
          {error && (
            <p
              role="alert"
              className="absolute left-[6%] right-[6%] top-[82.0%] text-center text-[clamp(11px,1.7vh,14px)] font-semibold text-[#C62828]"
            >
              {error}
            </p>
          )}
        </form>
      </div>
    </div>
  );
}
