import { useCallback, useEffect, useRef, useState } from "react";
import { ChevronLeft, MapPin, Pencil, RefreshCw, X } from "lucide-react";
import { formatAutomationDaysLabel } from "../services/storage";
import {
  fetchDetailedWeather,
  type DetailedWeather,
} from "../services/weather";
import type { AutomationItem, WeatherSettings } from "../types/reminder";
import { BrushStrokeRow } from "./BrushStrokeRow";

interface WeatherReportViewProps {
  weatherSettings: WeatherSettings;
  weatherAutomations: AutomationItem[];
  onBack: () => void;
  onSaveWeather: (settings: WeatherSettings) => void;
  onOpenAddWeather: () => void;
  onEditWeatherAutomation: (item: AutomationItem) => void;
  onToast: (message: string) => void;
}

function formatTime12(hour: number, minute: number): string {
  const d = new Date();
  d.setHours(hour, minute, 0, 0);
  return new Intl.DateTimeFormat("en-US", {
    hour: "numeric",
    minute: "2-digit",
    hour12: true,
  }).format(d);
}

export function WeatherReportView({
  weatherSettings,
  weatherAutomations,
  onBack,
  onSaveWeather,
  onOpenAddWeather,
  onEditWeatherAutomation,
  onToast,
}: WeatherReportViewProps) {
  const [cityInput, setCityInput] = useState(
    () => weatherSettings.city.trim()
  );
  const [cityDialogOpen, setCityDialogOpen] = useState(false);
  const [weather, setWeather] = useState<DetailedWeather | null>(null);
  const [loading, setLoading] = useState(true);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const loadWeather = useCallback(async (targetCity: string) => {
    setLoading(true);
    setErrorMsg(null);
    try {
      const data = await fetchDetailedWeather(targetCity);
      setWeather(data);
    } catch (err) {
      setErrorMsg(
        err instanceof Error ? err.message : "Could not load weather."
      );
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    const initialCity = weatherSettings.city.trim();
    setCityInput(initialCity);
    if (initialCity) void loadWeather(initialCity);
    else { setWeather(null); setLoading(false); setErrorMsg(null); }
  }, [weatherSettings.city, loadWeather]);

  // Request the device's current coordinates when the Weather page opens.
  // The native side must return a verified district before weather is refreshed.
  const locationRequestedRef = useRef(false);
  useEffect(() => {
    const handleDistrictDetected = (event: Event) => {
      const detail = (event as CustomEvent<{ city?: string }>).detail;
      const district = detail?.city?.trim();
      if (!district) return;
      setCityInput(district);
      setErrorMsg(null);
      onSaveWeather({
        city: district,
        language: "en",
        enabled: weatherSettings.enabled,
      });
      void loadWeather(district);
    };
    const handleDistrictError = (event: Event) => {
      const detail = (event as CustomEvent<{ message?: string }>).detail;
      if (!weatherSettings.city.trim()) {
        setLoading(false);
        setErrorMsg(detail?.message || "Could not identify your district from device location.");
      }
    };

    window.addEventListener("remindo-city-detected", handleDistrictDetected);
    window.addEventListener("remindo-city-error", handleDistrictError);

    if (!locationRequestedRef.current) {
      locationRequestedRef.current = true;
      const nativeBridge = (window as Window & {
        RemindoNative?: { requestCityLocation?: () => boolean };
      }).RemindoNative;
      nativeBridge?.requestCityLocation?.();
    }

    return () => {
      window.removeEventListener("remindo-city-detected", handleDistrictDetected);
      window.removeEventListener("remindo-city-error", handleDistrictError);
    };
  }, [loadWeather, onSaveWeather, weatherSettings.city, weatherSettings.enabled]);

  const handleCitySubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = cityInput.trim();
    if (!trimmed) {
      onToast("Enter your district first.");
      return;
    }
    onSaveWeather({
      city: trimmed,
      language: "en",
      enabled: weatherSettings.enabled,
    });
    void loadWeather(trimmed);
    setCityDialogOpen(false);
  };

  return (
    <div className="automation-sage-mist flex min-h-screen flex-col text-[#1E2523]">
      <div className="mx-auto flex w-full max-w-md flex-1 flex-col">
        {/* Top Bar */}
        <header className="relative flex items-center justify-center px-5 pt-6 pb-4">
          <button
            type="button"
            onClick={onBack}
            aria-label="Back"
            className="absolute left-1 flex h-11 w-11 items-center justify-center rounded-xl text-[#2A3330] transition-colors hover:bg-black/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#4E9D80]"
          >
            <ChevronLeft className="h-6 w-6" />
          </button>

          <h1 className="text-[18px] font-semibold tracking-tight text-[#1E2523]">
            Weather
          </h1>

          <button
            type="button"
            onClick={() => cityInput.trim() ? void loadWeather(cityInput) : onToast("Add your district first.")}
            aria-label="Refresh weather"
            className="absolute right-5 flex h-10 w-10 items-center justify-center rounded-xl text-[#2A3330] transition-colors hover:bg-black/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#4E9D80]"
          >
            <RefreshCw
              className={`h-4 w-4 ${loading ? "animate-spin" : ""}`}
            />
          </button>
        </header>

        <div className="flex flex-1 flex-col px-5 pt-1 pb-8">
          <div className="space-y-4">
            {/* Current city and edit control */}
            <div className="flex min-h-[48px] items-center gap-2 px-1">
              <span className="relative flex h-5 w-5 shrink-0 items-center justify-center text-[#F97316]">
                <MapPin className="h-5 w-5" />
                <span aria-hidden="true" className="absolute left-[8px] top-[6px] h-[4px] w-[4px] rounded-full bg-[#F97316]" />
              </span>
              <p className="text-[16px] font-bold text-black">
                {weatherSettings.city.trim() || "District not confirmed"}
              </p>
              <button
                type="button"
                onClick={() => {
                  setCityInput(weatherSettings.city.trim());
                  setCityDialogOpen(true);
                }}
                aria-label="Add your district"
                title={weatherSettings.city.trim() ? "Change district" : "Add district"}
                className="ml-0.5 flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-[#F5FAF7] text-[#4E9D80] transition-colors hover:bg-[#E7F3ED] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#4E9D80]"
              >
                <Pencil className="h-3.5 w-3.5" />
              </button>
            </div>

            {/* Current Weather Hero (unboxed) */}
            <div aria-label="Current weather details" className="px-1">
              {loading && !weather ? (
                <div className="flex flex-col items-center justify-center py-6 text-center">
                  <RefreshCw className="h-6 w-6 animate-spin text-[#4E9D80]" />
                  <p className="mt-2 text-sm font-medium text-[#66736E]">
                    Fetching live weather...
                  </p>
                </div>
              ) : errorMsg && !weather ? (
                <div className="py-6 text-center">
                  <p className="text-sm font-semibold text-red-600">
                    {errorMsg}
                  </p>
                  <button
                    type="button"
                    onClick={() => void loadWeather(cityInput)}
                    className="mt-3 rounded-full bg-[#4E9D80]/12 px-4 py-2 text-xs font-semibold text-[#4E9D80]"
                  >
                    Try again
                  </button>
                </div>
              ) : !weatherSettings.city.trim() ? (
                <div className="py-6 text-center">
                  <p className="text-sm font-semibold text-[#66736E]">
                    Add your district to see the weather report.
                  </p>
                </div>
              ) : (
                weather && (
                  <>
                    <div className="flex items-center gap-4 py-2">
                      <img
                        src="./automation-assets/weather-sun-cloud.png"
                        alt=""
                        className="h-[74px] w-auto shrink-0 object-contain"
                      />
                      <div>
                        <p className="font-mono-tabular text-[42px] font-bold leading-none text-[#1E2523]">
                          {weather.temperatureC}°C
                        </p>
                        <p className="mt-1.5 text-[13px] font-medium text-[#66736E]">
                          Feels like {weather.feelsLikeC}°C
                        </p>
                      </div>
                    </div>

                    {errorMsg && (
                      <p className="mt-2 text-xs font-medium text-red-600">
                        {errorMsg}
                      </p>
                    )}
                  </>
                )
              )}
            </div>

            {/* Add weather Button */}
            <div>
              <button
                type="button"
                onClick={onOpenAddWeather}
                className="flex min-h-[54px] w-full items-center justify-center rounded-[28px] bg-[#F97316] px-5 py-3.5 text-[15.5px] font-semibold text-white shadow-sm transition-colors hover:bg-[#EA580C] active:scale-[0.99] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#1E2523]"
              >
                Add Weather Report
              </button>
            </div>

            {weatherAutomations.length > 0 && (
              <div className="-mx-2.5 space-y-4 pt-2">
                {[...weatherAutomations]
                  .sort((a, b) =>
                    a.hour !== b.hour ? a.hour - b.hour : a.minute - b.minute
                  )
                  .map((auto, index) => {
                    const dayLabel = formatAutomationDaysLabel(auto.days);
                    const rightLabel = `${dayLabel}\n${formatTime12(auto.hour, auto.minute)}`;
                    return (
                      <div
                        key={auto.id}
                        className={auto.enabled ? undefined : "opacity-60"}
                      >
                        <BrushStrokeRow
                          index={index}
                          title={`Weather Report ${auto.city}`}
                          subtitle={rightLabel}
                          showSerialNumber={false}
                          onClick={() => onEditWeatherAutomation(auto)}
                        />
                      </div>
                    );
                  })}
              </div>
            )}
          </div>
        </div>
      </div>

      {cityDialogOpen && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/30 px-5"
          onMouseDown={(event) => {
            if (event.target === event.currentTarget) setCityDialogOpen(false);
          }}
        >
          <form
            onSubmit={handleCitySubmit}
            role="dialog"
            aria-modal="true"
            aria-labelledby="change-city-title"
            className="w-full max-w-sm rounded-3xl border border-[#DCEBE3] bg-[#F5FAF7] p-5 shadow-xl"
          >
            <div className="mb-4 flex items-center justify-between">
              <h2 id="change-city-title" className="text-[17px] font-semibold text-[#1E2523]">
                Change district
              </h2>
              <button
                type="button"
                onClick={() => setCityDialogOpen(false)}
                aria-label="Close"
                className="flex h-8 w-8 items-center justify-center rounded-full text-[#66736E] hover:bg-black/5"
              >
                <X className="h-4 w-4" />
              </button>
            </div>
            <input
              autoFocus
              type="text"
              value={cityInput}
              onChange={(event) => setCityInput(event.target.value)}
              placeholder="Enter your district (e.g. Bengaluru Urban)"
              aria-label="District"
              className="min-h-[48px] w-full rounded-xl border border-[#DCEBE3] bg-white/70 px-4 text-[15px] font-medium text-[#1E2523] placeholder:text-[#66736E]/70 focus:border-[#4E9D80] focus:outline-none"
            />
            <button
              type="submit"
              className="mt-4 min-h-[46px] w-full rounded-full bg-[#4E9D80] px-4 text-[14px] font-semibold text-white transition-colors hover:bg-[#3F896E] active:scale-[0.99]"
            >
              Save district
            </button>
          </form>
        </div>
      )}
    </div>
  );
}
