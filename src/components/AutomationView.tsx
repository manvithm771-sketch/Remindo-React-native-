import { useEffect, useState } from "react";
import { MapPin } from "lucide-react";
import { fetchWeatherSnapshot } from "../services/weather";
import { triggerTapHaptic } from "../services/soundEffects";

interface AutomationViewProps {
  defaultCity?: string;
  onOpenSetup: (presetKind: "tablets" | "auto" | "hydration") => void;
  onOpenWeather: () => void;
  onOpenDropbuy: () => void;
}

// 5x7 LED dot-matrix patterns matching the uploaded clock digits (including slashed 0)
const DIGIT_DOTS: Record<string, string[]> = {
  "0": [
    "01110",
    "10001",
    "10011",
    "10101",
    "11001",
    "10001",
    "01110",
  ],
  "1": [
    "00100",
    "01100",
    "00100",
    "00100",
    "00100",
    "00100",
    "01110",
  ],
  "2": [
    "01110",
    "10001",
    "00001",
    "00110",
    "01000",
    "10000",
    "11111",
  ],
  "3": [
    "01110",
    "10001",
    "00001",
    "00110",
    "00001",
    "10001",
    "01110",
  ],
  "4": [
    "00010",
    "00110",
    "01010",
    "10010",
    "11111",
    "00010",
    "00010",
  ],
  "5": [
    "11111",
    "10000",
    "11110",
    "00001",
    "00001",
    "10001",
    "01110",
  ],
  "6": [
    "00110",
    "01000",
    "10000",
    "11110",
    "10001",
    "10001",
    "01110",
  ],
  "7": [
    "11111",
    "00001",
    "00010",
    "00100",
    "01000",
    "01000",
    "01000",
  ],
  "8": [
    "01110",
    "10001",
    "10001",
    "01110",
    "10001",
    "10001",
    "01110",
  ],
  "9": [
    "01110",
    "10001",
    "10001",
    "01111",
    "00001",
    "00010",
    "01100",
  ],
};

function DotMatrixClock({ date }: { date: Date }) {
  const hh = String(date.getHours()).padStart(2, "0");
  const mm = String(date.getMinutes()).padStart(2, "0");
  const ss = String(date.getSeconds()).padStart(2, "0");
  const chars = [hh[0], hh[1], ":", mm[0], mm[1], ":", ss[0], ss[1]];

  const step = 11;
  const r = 4.2;
  const digitW = 5 * step;
  const colonW = 2.2 * step;
  const gap = 8;

  let cursorX = 10;
  const circles: Array<{ cx: number; cy: number; fill: string }> = [];

  for (const ch of chars) {
    if (ch === ":") {
      const cx = cursorX + colonW / 2;
      circles.push({ cx, cy: 10 + 2 * step, fill: "#F32613" });
      circles.push({ cx, cy: 10 + 4.3 * step, fill: "#F32613" });
      cursorX += colonW + gap;
    } else {
      const grid = DIGIT_DOTS[ch] ?? DIGIT_DOTS["0"];
      for (let row = 0; row < 7; row++) {
        for (let col = 0; col < 5; col++) {
          if (grid[row][col] === "1") {
            circles.push({
              cx: cursorX + col * step + step / 2,
              cy: 10 + row * step + step / 2,
              fill: "#0E0E0E",
            });
          }
        }
      }
      cursorX += digitW + gap;
    }
  }

  const totalW = cursorX - gap + 10;
  const totalH = 10 + 7 * step + 10;

  return (
    <svg
      viewBox={`0 0 ${totalW} ${totalH}`}
      aria-label={`${hh}:${mm}:${ss}`}
      className="mx-auto h-auto w-full max-w-[330px]"
    >
      {circles.map((c, idx) => (
        <circle key={idx} cx={c.cx} cy={c.cy} r={r} fill={c.fill} />
      ))}
    </svg>
  );
}

const SOFT_DIGIT_PATHS: Record<string, string> = {
  "0": "M10,2.5 C15.2,2.5 17.8,7.2 17.8,16 C17.8,24.8 15.2,29.5 10,29.5 C4.8,29.5 2.2,24.8 2.2,16 C2.2,7.2 4.8,2.5 10,2.5 Z",
  "1": "M10.5,2.5 L10.5,29.5",
  "2": "M3.8,7.8 C7.2,2.4 16.5,2.4 16.5,9.5 C16.5,15.6 8.5,21.2 3.2,29.2 L17.6,29.2",
  "3": "M4.2,5.8 C7.4,2.2 16.2,2.8 16.2,8.6 C16.2,13.2 11.8,15.2 8,15.2 C12.8,15.2 17,18.2 17,23.4 C17,28.6 11.8,30.2 4.2,27.8",
  "4": "M14.5,29.5 L14.5,2.5 L3,20 L18.2,20",
  "5": "M16.2,2.8 L5,2.8 L4,14.5 C6.8,12.6 16.8,12.8 16.8,21.5 C16.8,28 11.8,30 4,27.6",
  "6": "M14.8,3 C8,3.6 3,10.2 3,20 C3,26.8 6.4,29.5 10.4,29.5 C14.8,29.5 17.4,26.2 17.4,21.4 C17.4,16.5 14,13.6 10,13.6 C6.2,13.6 3.5,16.6 3,20",
  "7": "M3.2,3 L17.4,3 L7.2,29.5",
  "8": "M10,15 C5.6,15 3.6,12 3.6,8.4 C3.6,4.6 6.5,2.4 10,2.4 C13.5,2.4 16.4,4.6 16.4,8.4 C16.4,12 14.4,15 10,15 Z M10,15 C5.2,15 2.6,18.5 2.6,23 C2.6,27.2 6,29.6 10,29.6 C14,29.6 17.4,27.2 17.4,23 C17.4,18.5 14.8,15 10,15 Z",
  "9": "M16.8,11.2 C16.8,16.2 13.6,19.2 9.6,19.2 C5.4,19.2 2.4,16.2 2.4,11 C2.4,5.6 5.8,2.4 10,2.4 C14.4,2.4 16.8,5.8 16.8,11.2 L16.6,16.8 C16.3,23.6 13.8,27.8 11,29.6",
  "/": "M13,4 L5,28",
};

function SoftPillClock({ date }: { date: Date }) {
  const dayStr = String(date.getDate()).padStart(2, "0");
  const monthStr = String(date.getMonth() + 1).padStart(2, "0");
  const chars = [dayStr[0], dayStr[1], "/", monthStr[0], monthStr[1]];

  const positions = [14, 40, 73, 104, 130];

  return (
    <div
      aria-label={`Current date ${dayStr} / ${monthStr}`}
      className="flex h-[68px] w-full items-center justify-center rounded-[18px] bg-gradient-to-b from-[#C9CBC3] via-[#D8DAD2] to-[#D4D6CE] px-3 shadow-[inset_0_4px_7px_rgba(0,0,0,0.16),inset_0_-2px_5px_rgba(255,255,255,0.38),0_1px_2px_rgba(71,23,0,0.1)]"
    >
      <svg
        viewBox="0 0 164 32"
        className="h-[34px] w-auto max-w-full"
        aria-hidden="true"
      >
        {chars.map((ch, idx) => {
          const x = positions[idx];
          return (
            <path
              key={idx}
              d={SOFT_DIGIT_PATHS[ch] ?? SOFT_DIGIT_PATHS["0"]}
              transform={`translate(${x}, 0)`}
              fill="none"
              stroke="#383836"
              strokeWidth={3.8}
              strokeLinecap="round"
              strokeLinejoin="round"
            />
          );
        })}
      </svg>
    </div>
  );
}

export function AutomationView({
  defaultCity,
  onOpenSetup,
  onOpenWeather,
  onOpenDropbuy,
}: AutomationViewProps) {
  const [now, setNow] = useState(() => new Date());
  const [weatherTemp, setWeatherTemp] = useState(28);
  const [weatherCond, setWeatherCond] = useState("Partly Cloudy");
  const [weatherCity, setWeatherCity] = useState(defaultCity?.trim() || "Bengaluru");

  useEffect(() => {
    const id = window.setInterval(() => setNow(new Date()), 1000);
    return () => window.clearInterval(id);
  }, []);

  useEffect(() => {
    const targetCity = defaultCity?.trim() || "Bengaluru";
    setWeatherCity(targetCity);
    let cancelled = false;
    fetchWeatherSnapshot(targetCity)
      .then((snap) => {
        if (cancelled) return;
        setWeatherCity(snap.city);
        setWeatherTemp(snap.temperatureC);
        setWeatherCond(snap.condition);
      })
      .catch(() => {});
    return () => {
      cancelled = true;
    };
  }, [defaultCity]);

  return (
    <div className="automation-paper-bg flex min-h-[calc(100vh-80px)] flex-col text-[#1E2523]">
      <main className="mx-auto w-full max-w-md flex-1 space-y-4 px-4 pt-8 pb-28">
        {/* Dot-Matrix Digital Clock Card */}
        <section
          aria-label="Current time"
          className="rounded-[24px] border-[2px] border-[#471700] bg-[#FEEBCC] px-4 py-4 shadow-[3px_4px_0_#471700]"
        >
          <DotMatrixClock date={now} />
        </section>

        {/* Weather Card */}
        <button
          type="button"
          onClick={() => { triggerTapHaptic(); onOpenWeather(); }}
          aria-label="Open Weather Report"
          className="block w-full rounded-[24px] border-[2px] border-[#471700] bg-[#FEEBCC] p-4 text-left shadow-[3px_4px_0_#471700] transition-transform duration-150 hover:-translate-y-0.5 active:scale-[0.985] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#471700]"
        >
          <div className="flex flex-col">
            <div className="flex items-start justify-between gap-3">
              <div>
                <p className="text-[15px] font-bold text-[#3E1C06]">
                  Call Weather Report
                </p>
                <p className="text-[12.5px] text-[#5B4938]">Every Day</p>
              </div>

              <p className="flex max-w-[45%] items-center gap-1 truncate text-[13px] font-medium text-[#1F1A17]">
                <MapPin className="h-3.5 w-3.5 shrink-0 fill-[#F32613] text-[#F32613]" />
                <span className="truncate">{weatherCity}</span>
              </p>
            </div>

            <div className="mt-3 flex items-center gap-3.5">
              <img
                src="./automation-assets/weather-sun-cloud.png"
                alt=""
                className="h-[62px] w-auto shrink-0 object-contain"
              />
              <div className="min-w-0">
                <p className="font-mono-tabular text-[26px] font-bold leading-none text-[#111111]">
                  {weatherTemp}°C
                </p>
                <p className="mt-1 truncate text-[13px] font-medium text-[#1F1A17]">
                  {weatherCond}
                </p>
              </div>
            </div>
          </div>
        </button>

        {/* Bottom Dual Reminder Cards */}
        <section className="grid grid-cols-2 gap-3">
          <div className="flex flex-col gap-2.5">
            <button
              type="button"
              onClick={() => { triggerTapHaptic(); onOpenSetup("tablets"); }}
              className="flex flex-1 flex-col items-center justify-between rounded-[24px] border-[2px] border-[#471700] bg-[#FEEBCC] px-3 py-4 text-center shadow-[3px_4px_0_#471700] transition-transform duration-150 hover:-translate-y-0.5 active:scale-[0.985] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#471700]"
            >
              <h2 className="w-full truncate text-center text-[14px] font-semibold text-[#181411]">
                Tablets Reminder
              </h2>

              <div className="my-3 flex h-[88px] w-full items-center justify-center">
                <img
                  src="./automation-assets/tablets-only.png"
                  alt="Tablets"
                  className="max-h-[76px] w-auto object-contain"
                />
              </div>

              <p className="text-center text-[12px] leading-snug text-[#181411]">
                Set once your Tablet Reminder,
                <br />
                Its auto Remind you every day
              </p>
            </button>

            <div className="flex h-[68px] w-full items-center justify-center">
              <span className="font-serif-greeting text-[28px] font-bold tracking-[-0.01em] text-[#3B1A08]">
                ReminDO
              </span>
            </div>
          </div>

          <div className="flex flex-col gap-2.5">
            <SoftPillClock date={now} />

            <button
              type="button"
              onClick={() => { triggerTapHaptic(); onOpenSetup("auto"); }}
              className="flex flex-1 flex-col items-center justify-between rounded-[24px] border-[2px] border-[#471700] bg-[#FEEBCC] px-3 py-4 text-center shadow-[3px_4px_0_#471700] transition-transform duration-150 hover:-translate-y-0.5 active:scale-[0.985] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#471700]"
            >
              <h2 className="w-full truncate text-center text-[14px] font-semibold text-[#181411]">
                Auto Reminder
              </h2>

              <div className="my-3 flex h-[88px] w-full items-center justify-center">
                <img
                  src="./automation-assets/auto-reminder-gear.png"
                  alt="Auto Reminder"
                  className="h-[84px] w-auto object-contain"
                />
              </div>

              <p className="text-center text-[12px] leading-snug text-[#181411]">
                Set Daily Task Reminder Once,
                <br />
                Its auto Remind you every day
              </p>
            </button>
          </div>
        </section>

        {/* Dropbuy Box */}
        <button
          type="button"
          onClick={() => { triggerTapHaptic(); onOpenDropbuy(); }}
          className="flex h-[156px] w-full flex-col items-start gap-2 rounded-[24px] border-[2px] border-[#471700] bg-[#FEEBCC] px-4 py-3 text-left shadow-[3px_4px_0_#471700] transition-transform duration-150 hover:-translate-y-0.5 active:scale-[0.985] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#471700]"
        >
          <h2 className="w-full text-left text-[16px] font-semibold text-[#181411]">Dropbuy</h2>
          <div className="flex min-h-0 w-full flex-1 items-center gap-4">
            <div className="flex h-[76px] w-[76px] shrink-0 items-center justify-center">
            <svg
              viewBox="0 0 96 88"
              role="img"
              aria-label="Colourful shopping bags"
              className="h-[72px] w-[76px] overflow-visible"
            >
              <defs>
                <linearGradient id="dropbuyBagCoral" x1="0" y1="0" x2="1" y2="1">
                  <stop offset="0%" stopColor="#FF9A62" />
                  <stop offset="100%" stopColor="#F04D48" />
                </linearGradient>
                <linearGradient id="dropbuyBagYellow" x1="0" y1="0" x2="1" y2="1">
                  <stop offset="0%" stopColor="#FFE879" />
                  <stop offset="100%" stopColor="#F5AE32" />
                </linearGradient>
                <linearGradient id="dropbuyBagTeal" x1="0" y1="0" x2="1" y2="1">
                  <stop offset="0%" stopColor="#75E1C0" />
                  <stop offset="100%" stopColor="#20A98E" />
                </linearGradient>
              </defs>
              <ellipse cx="49" cy="79" rx="39" ry="5" fill="#8A674B" opacity=".18" />
              <path d="M9 30h36l4 43H13z" fill="url(#dropbuyBagCoral)" />
              <path d="M17 31c0-12 4-19 10-19s10 7 10 19" fill="none" stroke="#C83D42" strokeWidth="4.5" strokeLinecap="round" />
              <path d="M14 35h4v33h-4z" fill="#FFFFFF" opacity=".18" />
              <path d="M34 30h42l5 45H30z" fill="url(#dropbuyBagTeal)" />
              <path d="M42 31c0-14 5-22 13-22s13 8 13 22" fill="none" stroke="#168B79" strokeWidth="4.5" strokeLinecap="round" />
              <path d="M36 37h4v32h-4z" fill="#FFFFFF" opacity=".22" />
              <path d="M28 42h42l3 32H25z" fill="url(#dropbuyBagYellow)" stroke="#E7A12B" strokeWidth="1" />
              <path d="M37 43c0-11 4-17 12-17s12 6 12 17" fill="none" stroke="#D99A27" strokeWidth="4" strokeLinecap="round" />
              <path d="M32 47h4v22h-4z" fill="#FFFFFF" opacity=".28" />
              <path d="M52 52l5 5 9-11" fill="none" stroke="#FFFFFF" strokeWidth="3.5" strokeLinecap="round" strokeLinejoin="round" opacity=".9" />
            </svg>
          </div>
            <div className="min-w-0 flex-1">
            <p className="text-[12px] leading-snug text-[#181411]">
              Add a product and set your target price. When the price drops to your target, Remindo will remind you.
            </p>
            </div>
          </div>
        </button>

        {/* Hydration Box */}
        <button
          type="button"
          onClick={() => { triggerTapHaptic(); onOpenSetup("hydration"); }}
          className="flex w-full items-center gap-4 rounded-[24px] border-[2px] border-[#471700] bg-[#FEEBCC] px-4 py-4 text-left shadow-[3px_4px_0_#471700] transition-transform duration-150 hover:-translate-y-0.5 active:scale-[0.985] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#471700]"
        >
          <div className="flex h-[76px] w-[76px] shrink-0 items-center justify-center">
            <img
              src="./automation-assets/hydration-drop.png"
              alt="Hydration"
              className="max-h-[72px] w-auto object-contain"
            />
          </div>

          <div className="min-w-0 flex-1">
            <h2 className="text-[16px] font-semibold text-[#181411]">
              Hydration
            </h2>
            <p className="mt-1 text-[12px] leading-snug text-[#181411]">
              Set your Hydration Reminder Once,
              <br />
              Its auto Remind you every day
            </p>
          </div>
        </button>
      </main>
    </div>
  );
}
