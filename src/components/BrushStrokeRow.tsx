interface BrushStrokeRowProps {
  index: number;
  title: string;
  subtitle?: string;
  showSerialNumber?: boolean;
  onClick?: () => void;
  topRightLabel?: string;
  stackRightMeta?: boolean;
}

export function BrushStrokeRow({
  index,
  title,
  subtitle,
  showSerialNumber = true,
  onClick,
  topRightLabel,
  stackRightMeta = false,
}: BrushStrokeRowProps) {
  const assetIndex = (index % 8) + 1;
  const hasCircleImage = index < 8;

  const inner = (
    <div className="flex w-full items-center gap-1.5">
      {showSerialNumber &&
        (hasCircleImage ? (
          <img
            src={`./brush-strokes/circle-${index + 1}.png`}
            alt={`${index + 1}`}
            className="h-[30px] w-[30px] shrink-0 object-contain"
          />
        ) : (
          <span className="font-mono-tabular flex h-[30px] w-[30px] shrink-0 items-center justify-center rounded-full border-[1.5px] border-[#2D2A26] text-[12px] font-semibold text-[#23211E]">
            {index + 1}
          </span>
        ))}

      <div className="relative flex min-h-[68px] flex-1 items-center px-6 py-3.5">
        <img
          src={`./brush-strokes/brush-${assetIndex}.png`}
          alt=""
          aria-hidden="true"
          className="pointer-events-none absolute inset-0 h-full w-full select-none object-fill"
        />

        <div className="relative z-10 flex w-full items-center justify-between gap-3">
          <span className="min-w-0 flex-1 text-[19px] font-medium leading-snug text-[#23211E]">
            {title}
          </span>
          {stackRightMeta ? (
            <div className="flex shrink-0 flex-col items-end justify-center gap-1">
              {topRightLabel && <span className="rounded-full bg-[#F7E7C9] px-2 py-0.5 text-[11px] font-semibold leading-tight text-[#6A4A2A]">{topRightLabel}</span>}
              {subtitle && <span className="font-mono-tabular whitespace-nowrap text-right text-[13.5px] font-medium leading-tight text-[#23211E]/85">{subtitle}</span>}
            </div>
          ) : (
            <>
              {topRightLabel && <span className="absolute -top-2 right-0 rounded-full bg-[#F7E7C9] px-2 py-0.5 text-[11px] font-semibold text-[#6A4A2A]">{topRightLabel}</span>}
              {subtitle && (
                <span className="font-mono-tabular shrink-0 whitespace-pre-line text-center text-[13.5px] font-medium leading-tight text-[#23211E]/85">
                  {subtitle}
                </span>
              )}
            </>
          )}
        </div>
      </div>
    </div>
  );

  if (onClick) {
    return (
      <button
        type="button"
        onClick={onClick}
        className="w-full text-left transition-transform duration-150 hover:translate-x-0.5 active:scale-[0.995] focus-visible:outline-2 focus-visible:outline-offset-4 focus-visible:outline-[#3478F6]"
      >
        {inner}
      </button>
    );
  }

  return inner;
}
