function conditionText(code: number): string {
  if (code === 0) return "clear skies";
  if (code === 1) return "mainly clear";
  if (code === 2) return "partly cloudy";
  if (code === 3) return "overcast";
  if (code === 45 || code === 48) return "foggy";
  if (code >= 51 && code <= 67) return "drizzle or rain";
  if (code >= 71 && code <= 77) return "snowfall";
  if (code >= 80 && code <= 82) return "rain showers";
  if (code >= 95 && code <= 99) return "thunderstorms";
  return "variable conditions";
}

interface GeocodingResponse {
  results?: Array<{
    latitude: number;
    longitude: number;
    name?: string;
  }>;
}

interface ForecastResponse {
  current: {
    time?: string;
    temperature_2m: number;
    relative_humidity_2m: number;
    apparent_temperature: number;
    weather_code: number;
    wind_speed_10m: number;
  };
  daily: {
    temperature_2m_max: number[];
    temperature_2m_min: number[];
    precipitation_probability_max: number[];
    sunrise: string[];
    sunset: string[];
  };
  hourly?: {
    time: string[];
    temperature_2m: number[];
    weather_code: number[];
  };
}

export async function buildWeatherReport(city: string, firstName = ""): Promise<string> {
  const trimmed = city.trim();
  if (!trimmed) {
    throw new Error("Enter a city first.");
  }

  const encodedCity = encodeURIComponent(trimmed);
  const geoRes = await fetch(
    `https://geocoding-api.open-meteo.com/v1/search?name=${encodedCity}&count=1&language=en&format=json`,
    { headers: { Accept: "application/json" } }
  );
  if (!geoRes.ok) {
    throw new Error(`Weather server returned HTTP ${geoRes.status}`);
  }

  const geo = (await geoRes.json()) as GeocodingResponse;
  if (!geo.results || geo.results.length === 0) {
    throw new Error("City not found. Check the spelling.");
  }

  const place = geo.results[0];
  const resolvedCity = place.name || trimmed;

  const forecastRes = await fetch(
    `https://api.open-meteo.com/v1/forecast?latitude=${place.latitude}&longitude=${place.longitude}` +
      `&current=temperature_2m,relative_humidity_2m,apparent_temperature,precipitation,weather_code,wind_speed_10m` +
      `&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset` +
      `&timezone=auto&forecast_days=1`,
    { headers: { Accept: "application/json" } }
  );
  if (!forecastRes.ok) {
    throw new Error(`Weather server returned HTTP ${forecastRes.status}`);
  }

  const forecast = (await forecastRes.json()) as ForecastResponse;
  const current = forecast.current;
  const daily = forecast.daily;

  const high = Math.trunc(daily.temperature_2m_max?.[0] ?? current.temperature_2m);
  const low = Math.trunc(daily.temperature_2m_min?.[0] ?? current.temperature_2m);
  const rain = Math.trunc(daily.precipitation_probability_max?.[0] ?? 0);
  const sunrise = format12Hour(daily.sunrise?.[0] ?? "");
  const sunset = format12Hour(daily.sunset?.[0] ?? "");
  const temp = Math.trunc(current.temperature_2m);
  const highC = high;
  const lowC = low;

  const rainAdvice =
    rain >= 60
      ? "Rain is likely today. Carry an umbrella if you're going outside."
      : "No significant rain is expected today. You can go outside freely without an umbrella.";

  let temperatureAdvice = "";
  if (highC < 23) {
    temperatureAdvice =
      " Today’s weather is cool, wear the light jokect when you go outside and avoid the cold water.";
  } else if (highC >= 24 && highC <= 30) {
    temperatureAdvice =
      " Today’s temperature is between 24 and 30 degrees Celsius. When you go outside take a lite sunscreen and today at least you drink 2 L of water.";
  } else if (highC >= 32 && highC <= 35) {
    temperatureAdvice =
      " Today’s temperature is between 32 and 35 degrees Celsius. When you go outside do not forget teh sunscreen. Today at least you drink 3 L of water.";
  }

  return `Here's your weather update for today. Today in ${resolvedCity}, the current temperature is ${temp} degrees Celsius. The highest temperature today will be around ${highC} degrees, and the lowest will be ${lowC} degrees. ${rainAdvice}${temperatureAdvice} The sun will rise at ${sunrise} and set at ${sunset}. That's your weather update, ${firstName.trim() || "there"}. Have a wonderful day!`;
}

export interface WeatherSnapshot {
  city: string;
  temperatureC: number;
  condition: string;
}

export interface HourlyWeatherSlot {
  id: string;
  timeLabel: string;
  kind: "weather" | "sunrise" | "sunset";
  weatherCode: number;
  temperatureC?: number;
  isNight?: boolean;
}

export interface DetailedWeather {
  city: string;
  country: string;
  temperatureC: number;
  feelsLikeC: number;
  condition: string;
  highC: number;
  lowC: number;
  humidityPercent: number;
  windKmh: number;
  rainChancePercent: number;
  sunrise: string;
  sunset: string;
  hourlySummary: string;
  hourlySlots: HourlyWeatherSlot[];
  spokenReport: string;
}

function titleCaseCondition(code: number): string {
  const raw = conditionText(code);
  return raw.replace(/\b\w/g, (ch) => ch.toUpperCase());
}

function format12Hour(isoLocal: string): string {
  const timePart = isoLocal.split("T")[1] ?? "";
  const [hStr, mStr] = timePart.split(":");
  const h24 = Number(hStr);
  const m = Number(mStr);
  if (Number.isNaN(h24) || Number.isNaN(m)) return timePart;
  const period = h24 >= 12 ? "PM" : "AM";
  const h12 = h24 % 12 === 0 ? 12 : h24 % 12;
  return `${h12}:${String(m).padStart(2, "0")} ${period}`;
}

function toLocalMinutesKey(isoLocal: string): number {
  // Format: YYYY-MM-DDTHH:MM -> comparable integer minutes for sorting
  const [datePart, timePart] = isoLocal.split("T");
  if (!datePart || !timePart) return 0;
  const [y, mo, d] = datePart.split("-").map(Number);
  const [h, mi] = timePart.split(":").map(Number);
  return Date.UTC(y, (mo || 1) - 1, d || 1, h || 0, mi || 0) / 60000;
}

function buildHourlySummary(codes: number[], lowC: number): string {
  const upcoming = codes.slice(0, 6);
  let lead = "Clear skies expected.";
  if (upcoming.some((c) => c >= 95)) {
    lead = "Thunderstorms likely early.";
  } else if (upcoming.some((c) => (c >= 51 && c <= 67) || (c >= 80 && c <= 82))) {
    lead = "Rain showers likely early.";
  } else if (upcoming.some((c) => c >= 71 && c <= 77)) {
    lead = "Snowfall expected early.";
  } else if (upcoming.some((c) => c === 45 || c === 48)) {
    lead = "Foggy conditions expected.";
  } else if (upcoming.some((c) => c === 3)) {
    lead = "Mostly cloudy skies.";
  } else if (upcoming.some((c) => c === 2 || c === 1)) {
    lead = "Partly cloudy skies.";
  }
  return `${lead} Low ${lowC}C.`;
}

export async function fetchDetailedWeather(city: string): Promise<DetailedWeather> {
  const trimmed = city.trim() || "Bengaluru";
  const encodedCity = encodeURIComponent(trimmed);
  const geoRes = await fetch(
    `https://geocoding-api.open-meteo.com/v1/search?name=${encodedCity}&count=1&language=en&format=json`,
    { headers: { Accept: "application/json" } }
  );
  if (!geoRes.ok) {
    throw new Error(`Weather server returned HTTP ${geoRes.status}`);
  }
  const geo = (await geoRes.json()) as {
    results?: Array<{
      latitude: number;
      longitude: number;
      name?: string;
      country?: string;
    }>;
  };
  if (!geo.results || geo.results.length === 0) {
    throw new Error("City not found. Check the spelling.");
  }
  const place = geo.results[0];
  const resolvedCity = place.name || trimmed;
  const country = place.country || "";

  const forecastRes = await fetch(
    `https://api.open-meteo.com/v1/forecast?latitude=${place.latitude}&longitude=${place.longitude}` +
      `&current=temperature_2m,relative_humidity_2m,apparent_temperature,precipitation,weather_code,wind_speed_10m` +
      `&hourly=temperature_2m,weather_code` +
      `&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset` +
      `&timezone=auto&forecast_days=2`,
    { headers: { Accept: "application/json" } }
  );
  if (!forecastRes.ok) {
    throw new Error(`Weather server returned HTTP ${forecastRes.status}`);
  }
  const forecast = (await forecastRes.json()) as ForecastResponse;
  const current = forecast.current;
  const daily = forecast.daily;

  const highC = Math.round(daily.temperature_2m_max?.[0] ?? current.temperature_2m);
  const lowC = Math.round(daily.temperature_2m_min?.[0] ?? current.temperature_2m);
  const rainChancePercent = Math.round(daily.precipitation_probability_max?.[0] ?? 0);
  const sunrise = (daily.sunrise?.[0] ?? "").slice(-5) || "--:--";
  const sunset = (daily.sunset?.[0] ?? "").slice(-5) || "--:--";
  const temperatureC = Math.round(current.temperature_2m);
  const feelsLikeC = Math.round(current.apparent_temperature);
  const humidityPercent = Math.round(current.relative_humidity_2m);
  const windKmh = Math.round(current.wind_speed_10m);
  const condition = titleCaseCondition(current.weather_code);

  // Build upcoming hourly slots + sunrise/sunset markers
  const nowMinutes = current.time ? toLocalMinutesKey(current.time) : 0;
  const hourlyTimes = forecast.hourly?.time ?? [];
  const hourlyTemps = forecast.hourly?.temperature_2m ?? [];
  const hourlyCodes = forecast.hourly?.weather_code ?? [];

  const rawSlots: Array<{ sortMin: number; slot: HourlyWeatherSlot }> = [];
  const pickedCodes: number[] = [];

  for (let i = 0; i < hourlyTimes.length; i++) {
    const tStr = hourlyTimes[i];
    const tMin = toLocalMinutesKey(tStr);
    if (nowMinutes > 0 && tMin < nowMinutes - 30) continue;
    if (pickedCodes.length >= 24) break;

    const code = hourlyCodes[i] ?? current.weather_code;
    const hourNum = Number((tStr.split("T")[1] ?? "12").split(":")[0]);
    pickedCodes.push(code);
    rawSlots.push({
      sortMin: tMin,
      slot: {
        id: `h-${tStr}`,
        timeLabel: format12Hour(tStr),
        kind: "weather",
        weatherCode: code,
        temperatureC: Math.round(hourlyTemps[i] ?? temperatureC),
        isNight: hourNum < 6 || hourNum >= 19,
      },
    });
  }

  if (rawSlots.length > 0) {
    const minWindow = rawSlots[0].sortMin;
    const maxWindow = rawSlots[rawSlots.length - 1].sortMin;
    for (const sr of daily.sunrise ?? []) {
      const m = toLocalMinutesKey(sr);
      if (m >= minWindow && m <= maxWindow) {
        rawSlots.push({
          sortMin: m,
          slot: {
            id: `sr-${sr}`,
            timeLabel: format12Hour(sr),
            kind: "sunrise",
            weatherCode: 0,
          },
        });
      }
    }
    for (const ss of daily.sunset ?? []) {
      const m = toLocalMinutesKey(ss);
      if (m >= minWindow && m <= maxWindow) {
        rawSlots.push({
          sortMin: m,
          slot: {
            id: `ss-${ss}`,
            timeLabel: format12Hour(ss),
            kind: "sunset",
            weatherCode: 0,
          },
        });
      }
    }
  }

  rawSlots.sort((a, b) => a.sortMin - b.sortMin);
  const hourlySlots = rawSlots.map((item) => item.slot);
  const hourlySummary = buildHourlySummary(
    pickedCodes.length > 0 ? pickedCodes : [current.weather_code],
    lowC
  );

  const spokenRainAdvice =
    rainChancePercent >= 60
      ? "Rain is likely today. Carry an umbrella if you're going outside."
      : "No significant rain is expected today. You can go outside freely without an umbrella.";
  let spokenTemperatureAdvice = "";
  if (highC >= 32) {
    spokenTemperatureAdvice =
      " It's going to be a hot day. Apply sunscreen before heading outside, avoid unnecessary exposure to strong sunlight, and today, drink at least 2 litres of water.";
  } else if (highC <= 24) {
    spokenTemperatureAdvice =
      " It's going to be a cool day. Consider wearing a light jacket when you go outside. Avoid very cold water if it makes you uncomfortable.";
  }
  const spokenReport = `Here's your weather update for today. Today in ${resolvedCity}, the current temperature is ${temperatureC} degrees Celsius. The highest temperature today will be around ${highC} degrees, and the lowest will be ${lowC} degrees. ${spokenRainAdvice}${spokenTemperatureAdvice} The sun will rise at ${sunrise} and set at ${sunset}. That's your weather update, boss. Have a wonderful day!`;

  return {
    city: resolvedCity,
    country,
    temperatureC,
    feelsLikeC,
    condition,
    highC,
    lowC,
    humidityPercent,
    windKmh,
    rainChancePercent,
    sunrise,
    sunset,
    hourlySummary,
    hourlySlots,
    spokenReport,
  };
}

export async function fetchWeatherSnapshot(city: string): Promise<WeatherSnapshot> {
  const trimmed = city.trim() || "Bengaluru";
  const encodedCity = encodeURIComponent(trimmed);
  const geoRes = await fetch(
    `https://geocoding-api.open-meteo.com/v1/search?name=${encodedCity}&count=1&language=en&format=json`,
    { headers: { Accept: "application/json" } }
  );
  if (!geoRes.ok) {
    throw new Error(`Weather server returned HTTP ${geoRes.status}`);
  }
  const geo = (await geoRes.json()) as GeocodingResponse;
  if (!geo.results || geo.results.length === 0) {
    throw new Error("City not found.");
  }
  const place = geo.results[0];
  const resolvedCity = place.name || trimmed;

  const forecastRes = await fetch(
    `https://api.open-meteo.com/v1/forecast?latitude=${place.latitude}&longitude=${place.longitude}` +
      `&current=temperature_2m,weather_code&timezone=auto&forecast_days=1`,
    { headers: { Accept: "application/json" } }
  );
  if (!forecastRes.ok) {
    throw new Error(`Weather server returned HTTP ${forecastRes.status}`);
  }
  const forecast = (await forecastRes.json()) as ForecastResponse;
  return {
    city: resolvedCity,
    temperatureC: Math.round(forecast.current.temperature_2m),
    condition: titleCaseCondition(forecast.current.weather_code),
  };
}
