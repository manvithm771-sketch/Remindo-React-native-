import { useEffect, useRef, useState } from "react";
import { Activity, ChevronDown, ChevronLeft, Pencil, Plus, RefreshCw, ShoppingBag, Target, TrendingDown, TrendingUp, Upload } from "lucide-react";
import { DropbuyStore } from "../services/storage";
import type { DropbuyProduct } from "../services/storage";
import { SwipeRightButton } from "./SwipeRightButton";
import { triggerTapHaptic } from "../services/soundEffects";

interface DropbuyViewProps {
  onBack: () => void;
}

interface ProductPreviewResult {
  requestId: string;
  cancelled: boolean;
  title?: string;
  imageUrl?: string;
  imageUrls?: string[];
  currentPrice?: string;
  currency?: string;
  url?: string;
  error?: string;
}

interface ProductDraft {
  url: string;
  title: string;
  imageUrl?: string;
  imageUrls?: string[];
  currentPrice?: string;
  currency?: string;
}

function createId(): string {
  return typeof crypto !== "undefined" && typeof crypto.randomUUID === "function"
    ? crypto.randomUUID()
    : `dropbuy-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
}

function getStoreName(url: string): string {
  try {
    return new URL(url).hostname.replace(/^www\\./, "");
  } catch {
    return "Product website";
  }
}


export function DropbuyView({ onBack }: DropbuyViewProps) {
  const [products, setProducts] = useState<DropbuyProduct[]>(() => DropbuyStore.all());
  const [linkDialogOpen, setLinkDialogOpen] = useState(false);
  const [productLink, setProductLink] = useState("");
  const loadingMetadata = false;
  const [previewRequestId, setPreviewRequestId] = useState("");
  const [isOpeningPreview, setIsOpeningPreview] = useState(false);
  const pendingPreviewRequestId = useRef("");
  const [draft, setDraft] = useState<ProductDraft | null>(null);
  const [targetPrice, setTargetPrice] = useState("");
  const [checkIntervalMinutes, setCheckIntervalMinutes] = useState("60");
  const [customInterval, setCustomInterval] = useState("");
  const [editCurrentPrice, setEditCurrentPrice] = useState("");
  const [currencyCode, setCurrencyCode] = useState("INR");
  const [priceRefreshing, setPriceRefreshing] = useState(false);
  const [notificationOptions, setNotificationOptions] = useState({ priceDrop: true, priceIncrease: false, targetHit: false, significantChange: false });
  const [metadataNotice, setMetadataNotice] = useState("");
  const [imageFailed, setImageFailed] = useState(false);
  const [imageIndex, setImageIndex] = useState(0);
  const activeDraftImage = draft?.imageUrls?.[imageIndex] || draft?.imageUrl;
  const [selectedProduct, setSelectedProduct] = useState<DropbuyProduct | null>(null);

  useEffect(() => {
    // Keep the Android status-bar area on the same universe-dust background
    // while the Add Product draft is open, not just on the Dropbuy list.
    window.RemindoNative?.setStatusBarBackground?.("UNIVERSE_DUST");
  }, [draft]);

  useEffect(() => {
    const handlePreviewOpened = (event: Event) => {
      const detail = (event as CustomEvent<{ requestId: string }>).detail;
      if (!detail || detail.requestId !== pendingPreviewRequestId.current) return;
      setIsOpeningPreview(false);
      setLinkDialogOpen(false);
    };
    const handlePreviewOpenError = (event: Event) => {
      const detail = (event as CustomEvent<{ requestId: string; error?: string }>).detail;
      if (!detail || detail.requestId !== pendingPreviewRequestId.current) return;
      pendingPreviewRequestId.current = "";
      setPreviewRequestId("");
      setIsOpeningPreview(false);
      setLinkDialogOpen(true);
      setMetadataNotice(detail.error || "The product website could not be opened. Check the link and try again.");
    };
    window.addEventListener("remindo-product-preview-opened", handlePreviewOpened);
    window.addEventListener("remindo-product-preview-open-error", handlePreviewOpenError);
    return () => {
      window.removeEventListener("remindo-product-preview-opened", handlePreviewOpened);
      window.removeEventListener("remindo-product-preview-open-error", handlePreviewOpenError);
    };
  }, []);

  useEffect(() => {
    if (!isOpeningPreview) return;
    const timeoutId = window.setTimeout(() => {
      pendingPreviewRequestId.current = "";
      setPreviewRequestId("");
      setIsOpeningPreview(false);
      setMetadataNotice("The product website did not start loading. Check your connection and try again.");
    }, 20000);
    return () => window.clearTimeout(timeoutId);
  }, [isOpeningPreview]);

  useEffect(() => {
    const handlePreviewResult = (event: Event) => {
      const result = (event as CustomEvent<ProductPreviewResult>).detail;
      if (!result || result.requestId !== pendingPreviewRequestId.current) return;
      setPreviewRequestId("");
      setIsOpeningPreview(false);
      pendingPreviewRequestId.current = "";
      if (result.cancelled) {
        setLinkDialogOpen(true);
        if (result.error) setMetadataNotice("Website could not load: " + result.error);
        return;
      }
      const nextDraft: ProductDraft = {
        url: productLink.trim(),
        title: result.title?.trim() || getStoreName(result.url || productLink.trim()),
        imageUrl: result.imageUrl || result.imageUrls?.[0] || undefined,
        imageUrls: result.imageUrls?.filter((url) => typeof url === "string" && url.trim()) || undefined,
        currentPrice: result.currentPrice?.replace(/[^0-9.,]/g, "").replace(/,/g, "") || undefined,
        currency: result.currency || (result.currentPrice?.includes("₹") ? "₹" : undefined),
      };
      setDraft(nextDraft);
      setEditCurrentPrice(nextDraft.currentPrice || "");
      setCurrencyCode(nextDraft.currency === "₹" ? "INR" : nextDraft.currency || "INR");
      setTargetPrice("");
      setMetadataNotice(nextDraft.currentPrice ? "" : "Select a product price in the website preview before confirming, or enter the current price manually if needed.");
      setImageFailed(false);
      setImageIndex(0);
      setProductLink("");
    };
    window.addEventListener("remindo-product-preview-result", handlePreviewResult);
    return () => window.removeEventListener("remindo-product-preview-result", handlePreviewResult);
  }, [previewRequestId, productLink]);

  useEffect(() => {
    const refreshProducts = () => setProducts(DropbuyStore.all());
    window.addEventListener("focus", refreshProducts);
    window.addEventListener("pageshow", refreshProducts);
    const handleVisibility = () => {
      if (document.visibilityState === "visible") refreshProducts();
    };
    document.addEventListener("visibilitychange", handleVisibility);
    return () => {
      window.removeEventListener("focus", refreshProducts);
      window.removeEventListener("pageshow", refreshProducts);
      document.removeEventListener("visibilitychange", handleVisibility);
    };
  }, []);

  const handleConfirmLink = () => {
    const rawLink = productLink.trim();
    let parsed: URL;
    try {
      parsed = new URL(rawLink);
    } catch {
      setMetadataNotice("Enter a valid product link.");
      return;
    }
    if ((parsed.protocol !== "https:" && parsed.protocol !== "http:") || !parsed.hostname) {
      setMetadataNotice("Use a valid http or https product link.");
      return;
    }

    const nativeBridge = window.RemindoNative;
    if (typeof nativeBridge?.openProductPreview !== "function") {
      setIsOpeningPreview(false);
      setMetadataNotice("The in-app product preview is available in the Remindo Android app.");
      return;
    }
    const requestId = createId();
    pendingPreviewRequestId.current = requestId;
    setPreviewRequestId(requestId);
    setIsOpeningPreview(true);
    setMetadataNotice("");
    setImageFailed(false);
    setImageIndex(0);
    // Invoke the Android JavaScript-interface method on its owning object.
    // Keep the receiver attached so the native bridge can open the product WebView.
    try {
      const accepted = nativeBridge.openProductPreview(parsed.toString(), requestId);
      if (accepted === false) {
        pendingPreviewRequestId.current = "";
        setPreviewRequestId("");
        setIsOpeningPreview(false);
        setLinkDialogOpen(true);
        setMetadataNotice("Could not open this product website. Please check the link and try again.");
      }
    } catch {
      pendingPreviewRequestId.current = "";
      setPreviewRequestId("");
      setIsOpeningPreview(false);
      setLinkDialogOpen(true);
      setMetadataNotice("Could not open this product website. Please check the link and try again.");
    }
  };

  const handleSaveProduct = (intervalOverride?: number) => {
    const amount = Number(targetPrice.replace(/,/g, "").trim());
    if (!draft || !Number.isFinite(amount) || amount <= 0) {
      setMetadataNotice("");
      return;
    }

    const saved: DropbuyProduct = {
      id: createId(),
      url: draft.url,
      title: draft.title,
      ...(activeDraftImage && !imageFailed ? { imageUrl: activeDraftImage } : {}),
      ...(editCurrentPrice.trim() ? { currentPrice: editCurrentPrice.replace(/,/g, "").trim() } : {}),
      currency: currencyCode,
      targetPrice: String(amount),
      checkIntervalMinutes: intervalOverride ?? Number(checkIntervalMinutes),
      createdAt: Date.now(),
    };
    try {
      const next = DropbuyStore.add(saved);
      setProducts(next);
      setDraft(null);
      setTargetPrice("");
      setCheckIntervalMinutes("60");
      setCustomInterval("");
      setEditCurrentPrice("");
      setMetadataNotice("");
      setImageFailed(false);
      setImageIndex(0);
    } catch (error) {
      setMetadataNotice(
        error instanceof Error ? error.message : "Unable to add this product. Please try again."
      );
    }
  };


  return (
    <div className={`${draft ? "bg-black text-white" : selectedProduct ? "bg-black text-white" : "dropbuy-silent-universe text-[#1E2523]"} black-universe-dust-bg flex min-h-screen flex-col`}>
      <div className="mx-auto flex w-full max-w-md flex-1 flex-col">
        <header className="relative flex items-center justify-center px-5 pt-6 pb-4">
          <button
            type="button"
            onClick={draft ? () => { setDraft(null); setTargetPrice(""); setMetadataNotice(""); } : selectedProduct ? () => setSelectedProduct(null) : onBack}
            aria-label="Back"
            className={`absolute left-1 flex h-11 w-11 items-center justify-center rounded-xl ${draft ? "text-white hover:bg-white/10 focus-visible:outline-white" : "text-[#1E2523] hover:bg-black/5 focus-visible:outline-[#1E2523]"} transition-colors focus-visible:outline-2 focus-visible:outline-offset-2`}
          >
            <ChevronLeft className="h-6 w-6" />
          </button>
          <h1 className={`${draft ? "text-[27px] font-bold text-white" : selectedProduct ? "text-[23px] font-semibold text-[#FADFB6]" : "text-[27px] font-semibold text-[#FADFB6]"} tracking-tight`}>
            {draft ? "Add product" : selectedProduct ? "Product details" : "Dropbuy"}
          </h1>
          {!draft && !selectedProduct && (
            <button
              type="button"
              aria-label="Add Dropbuy"
              onClick={() => { triggerTapHaptic(); setProductLink(""); setMetadataNotice(""); setLinkDialogOpen(true); }}
              className="absolute right-5 flex h-12 w-12 shrink-0 items-center justify-center rounded-full bg-[#B95B1F] text-white shadow-xs transition-transform duration-150 hover:opacity-95 active:scale-95 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#19191D]"
            >
              <Plus className="h-6 w-6 stroke-[2.5]" />
            </button>
          )}
        </header>

        {selectedProduct ? (
          <main className="flex flex-1 flex-col gap-4 px-5 pt-3 pb-8">
            <section className="grid grid-cols-2 gap-3">
              <div className="rounded-2xl border-2 border-[#471700] bg-[#FEEBCC] p-4">
                <p className="mb-1 text-[11px] font-semibold uppercase tracking-wide text-[#795C3F]">Current price</p>
                <p className="break-words text-[18px] font-bold text-[#181411]">{selectedProduct.currentPrice ? `${selectedProduct.currency ? selectedProduct.currency + " " : ""}${selectedProduct.currentPrice}` : "Not available"}</p>
              </div>
              <div className="rounded-2xl border-2 border-[#471700] bg-[#FEEBCC] p-4">
                <p className="mb-1 text-[11px] font-semibold uppercase tracking-wide text-[#795C3F]">Target price</p>
                <p className="break-words text-[18px] font-bold text-[#181411]">{selectedProduct.currency ? `${selectedProduct.currency} ` : ""}{selectedProduct.targetPrice}</p>
              </div>
            </section>
            <section className="rounded-2xl border-2 border-[#471700] bg-[#FEEBCC] p-3">
              <p className="mb-2 text-[11px] font-semibold uppercase tracking-wide text-[#795C3F]">Product image</p>
              <div className="flex min-h-[190px] items-center justify-center overflow-hidden rounded-xl bg-[#FADFB6]">
                {selectedProduct.imageUrl ? <img src={selectedProduct.imageUrl} alt={selectedProduct.title} className="max-h-[280px] w-full object-contain" /> : <div className="flex flex-col items-center gap-2 py-8 text-[#8B735D]"><ShoppingBag className="h-10 w-10" /><span className="text-xs">Image not available</span></div>}
              </div>
            </section>
            <section className="space-y-3 rounded-2xl border-2 border-[#471700] bg-[#FEEBCC] p-4">
              <h2 className="text-[11px] font-semibold uppercase tracking-wide text-[#795C3F]">Product details</h2>
              <div><p className="text-[11px] text-[#795C3F]">Product name</p><p className="break-words text-[14px] font-semibold text-[#181411]">{selectedProduct.title}</p></div>
              <div><p className="text-[11px] text-[#795C3F]">Product link</p><a href={selectedProduct.url} target="_blank" rel="noreferrer" className="break-all text-[12px] text-[#70401F] underline">{selectedProduct.url}</a></div>
              <div><p className="text-[11px] text-[#795C3F]">Store</p><p className="text-[13px] font-medium text-[#181411]">{getStoreName(selectedProduct.url)}</p></div>
              <div><p className="text-[11px] text-[#795C3F]">Price check interval</p><p className="text-[13px] font-medium text-[#181411]">{selectedProduct.checkIntervalMinutes ? ({ 5: "5 minutes", 10: "10 minutes", 20: "20 minutes", 30: "30 minutes", 45: "45 minutes", 60: "1 hour", 75: "1 hour 15 minutes", 90: "1 hour 30 minutes", 120: "2 hours", 150: "2 hours 30 minutes" } as Record<number, string>)[selectedProduct.checkIntervalMinutes] || `${selectedProduct.checkIntervalMinutes} minutes` : "6 hours"}</p></div>
            </section>
            <section className="rounded-2xl border-2 border-[#471700] bg-[#FEEBCC] p-4">
              <p className="mb-1 text-[11px] font-semibold uppercase tracking-wide text-[#795C3F]">Last checked time</p>
              <p className="text-[14px] font-semibold text-[#181411]">{selectedProduct.lastCheckedAt ? new Date(selectedProduct.lastCheckedAt).toLocaleString() : "Waiting for first price check"}</p>
              {selectedProduct.lastCheckError && <p className="mt-2 text-[12px] leading-relaxed text-[#A33B26]">{selectedProduct.lastCheckError}</p>}
              {selectedProduct.alerted && <p className="mt-2 text-[12px] font-semibold text-[#28623C]">Target reached · Reminder call requested</p>}
            </section>
          </main>
         ) : draft ? (
          <main className="flex flex-1 flex-col gap-4 px-5 pt-1 pb-8">
            <div className="flex items-center justify-between">
              <button type="button" onClick={() => { setDraft(null); setTargetPrice(""); setMetadataNotice(""); }} aria-label="Back" className="flex h-12 w-12 items-center justify-center rounded-[15px] border-2 border-[#B8B4A2] bg-[#211F18]/80 text-[#E8E2CE]"><ChevronLeft className="h-6 w-6" /></button>
              <h1 className="rounded-[13px] border-2 border-[#B8B4A2] bg-[#211F18]/80 px-4 py-2 text-[16px] font-extrabold uppercase tracking-wide text-[#E8E2CE]">Add Product</h1>
            </div>
            <section className="space-y-3">
              <div className="w-fit rounded-md border-2 border-[#B8B4A2] bg-[#211F18]/80 px-3 py-1 text-[11px] font-extrabold uppercase tracking-[0.16em] text-[#E8E2CE]">Product Information</div>
              <div className="space-y-1.5"><p className="text-[11px] font-extrabold uppercase tracking-[0.17em] text-[#B8B4A2]">Product Name</p><div className="flex min-h-[106px] items-center gap-4 rounded-[18px] border-2 border-[#B8B4A2] bg-[#080704]/95 px-4 py-3"><Pencil className="h-5 w-5 shrink-0 text-[#D1CDBB]" /><p className="min-w-0 break-words text-[14px] font-bold leading-[1.35] text-[#F1EEDC]">{draft.title}</p></div></div>
              <div className="space-y-1.5"><p className="text-[11px] font-extrabold uppercase tracking-[0.17em] text-[#B8B4A2]">Product URL</p><div className="flex min-h-[54px] items-center gap-3 rounded-[18px] border-2 border-[#B8B4A2] bg-[#080704]/95 px-4 py-3"><ShoppingBag className="h-5 w-5 shrink-0 text-[#D1CDBB]" /><a href={draft.url} target="_blank" rel="noreferrer" title={draft.url} className="min-w-0 flex-1 truncate text-[12px] font-semibold text-[#B8B4A2] no-underline">{draft.url}</a></div></div>
            </section>
            <section className="space-y-3">
              <div className="w-fit rounded-md border-2 border-[#B8B4A2] bg-[#211F18]/80 px-3 py-1 text-[11px] font-extrabold uppercase tracking-[0.16em] text-[#E8E2CE]">Image</div>
              <div className="flex items-center gap-3">
                <div className="flex h-[112px] w-[112px] shrink-0 items-center justify-center overflow-hidden rounded-[17px] border-2 border-[#B8B4A2] bg-[#211F18]">{activeDraftImage && !imageFailed ? <img src={activeDraftImage} alt={draft.title} onError={() => { if (draft.imageUrls && imageIndex + 1 < draft.imageUrls.length) setImageIndex((index) => index + 1); else setImageFailed(true); }} className="h-full w-full object-contain" /> : <ShoppingBag className="h-9 w-9 text-[#B8B4A2]" />}</div>
                <div className="flex min-w-0 flex-1 flex-col gap-2">
                  <label className="flex min-h-[46px] cursor-pointer items-center justify-center gap-2 rounded-[14px] border-2 border-[#B8B4A2] bg-[#35A85C] px-2 text-[13px] font-extrabold uppercase tracking-wide text-[#07170B]"><Upload className="h-4 w-4" /> Change Image<input type="file" accept="image/*" className="hidden" onChange={(event) => { const input = event.currentTarget; const file = input.files?.[0]; if (!file) return; const reader = new FileReader(); reader.onload = () => { const value = String(reader.result || ""); if (value.startsWith("data:image/")) { setDraft((current) => current ? { ...current, imageUrl: value, imageUrls: [value] } : current); setImageIndex(0); setImageFailed(false); } }; reader.readAsDataURL(file); input.value = ""; }} /></label>
                  <button type="button" onClick={() => { setDraft((current) => current ? { ...current, imageUrl: undefined, imageUrls: [] } : current); setImageFailed(true); setImageIndex(0); }} className="min-h-[46px] rounded-[14px] border-2 border-[#B8B4A2] bg-[#211F18] px-3 text-[13px] font-extrabold uppercase tracking-wide text-[#E8E2CE]">Remove</button>
                </div>
              </div>
            </section>
            <section className="space-y-3">
              <div className="w-fit rounded-md border-2 border-[#B8B4A2] bg-[#211F18]/80 px-3 py-1 text-[11px] font-extrabold uppercase tracking-[0.16em] text-[#E8E2CE]">Pricing</div>
              <div className="space-y-1.5"><label className="text-[12px] font-bold tracking-wide text-[#B8B4A2]">Currency</label><div className="flex min-h-[70px] items-center gap-3 rounded-[17px] border-2 border-[#B8B4A2] bg-[#211F18] px-4"><div className="flex h-11 w-11 items-center justify-center rounded-xl border border-[#78C99B] bg-[#214A32] text-[22px] font-bold text-[#8BD6A8]">{currencyCode === "INR" ? "₹" : currencyCode === "USD" ? "$" : currencyCode === "EUR" ? "€" : "£"}</div><div className="min-w-0 flex-1"><p className="text-[14px] font-extrabold text-[#E8E2CE]">{currencyCode}</p><p className="text-[12px] font-semibold text-[#A9A18E]">{(currencyCode === "INR" ? "Indian Rupee" : currencyCode === "USD" ? "US Dollar" : currencyCode === "EUR" ? "Euro" : "British Pound")}</p></div><select aria-label="Currency" value={currencyCode} onChange={(event) => setCurrencyCode(event.target.value)} className="max-w-[100px] bg-transparent text-[12px] font-semibold text-[#E8E2CE] outline-none"><option value="INR">INR</option><option value="USD">USD</option><option value="EUR">EUR</option><option value="GBP">GBP</option></select><ChevronDown className="h-4 w-4 text-[#D1CDBB]" /></div></div>
              <div className="space-y-1.5"><label htmlFor="dropbuy-current-price" className="block text-[11px] font-extrabold uppercase tracking-[0.17em] text-[#B8B4A2]">Current Price</label><div className="flex items-center gap-2"><input id="dropbuy-current-price" type="number" inputMode="decimal" min="0" step="0.01" value={editCurrentPrice} onChange={(event) => setEditCurrentPrice(event.target.value)} placeholder="₹ 499.00" className="h-[51px] min-w-0 flex-1 rounded-[15px] border-2 border-[#B8B4A2] bg-[#211F18] px-4 text-[13px] font-semibold text-[#E8E2CE] placeholder:text-[#8E8879] outline-none focus:border-[#E8E2CE]" /><button type="button" aria-label="Refresh current price" disabled={priceRefreshing} onClick={() => { const bridge = window.RemindoNative; if (!bridge?.fetchProductMetadata) { setMetadataNotice("Price refresh is available in the Remindo Android app."); return; } const requestId = createId(); setPriceRefreshing(true); const listener = (event: Event) => { const detail = (event as CustomEvent<{requestId:string;currentPrice?:string;currency?:string;error?:string}>).detail; if (detail?.requestId !== requestId) return; window.removeEventListener("remindo-product-metadata", listener); setPriceRefreshing(false); if (detail.currentPrice) setEditCurrentPrice(detail.currentPrice.replace(/[^0-9.,]/g,"").replace(/,/g,"")); if (detail.currency) setCurrencyCode(detail.currency === "₹" ? "INR" : detail.currency); if (detail.error) setMetadataNotice(detail.error); }; window.addEventListener("remindo-product-metadata", listener); if (!bridge.fetchProductMetadata(draft.url, requestId)) { window.removeEventListener("remindo-product-metadata", listener); setPriceRefreshing(false); setMetadataNotice("Could not refresh the product price."); } }} className="flex h-[60px] w-[60px] shrink-0 items-center justify-center rounded-[16px] border-2 border-[#B8B4A2] bg-[#214A32] text-[#8BD6A8] disabled:opacity-50"><RefreshCw className={`h-6 w-6 ${priceRefreshing ? "animate-spin" : ""}`} /></button></div></div>
              <div className="space-y-1.5"><label htmlFor="dropbuy-target-price" className="block text-[11px] font-extrabold uppercase tracking-[0.17em] text-[#B8B4A2]">Target Price</label><input id="dropbuy-target-price" type="number" inputMode="decimal" min="0.01" step="0.01" value={targetPrice} onChange={(event) => setTargetPrice(event.target.value)} placeholder="Enter target price" className="h-[51px] w-full rounded-[15px] border-2 border-[#B8B4A2] bg-[#211F18] px-4 text-[14px] font-semibold text-[#E8E2CE] placeholder:text-[#8E8879] outline-none focus:border-[#E8E2CE]" /></div>
            </section>
            <section className="space-y-3">
              <div className="w-fit rounded-md border-2 border-[#B8B4A2] bg-[#211F18]/80 px-3 py-1 text-[11px] font-extrabold uppercase tracking-[0.16em] text-[#E8E2CE]">Check Frequency</div>
              <div className="grid grid-cols-4 gap-2">
                {[["15","15m"],["30","30m"],["60","1h"],["120","2h"],["240","4h"],["360","6h"],["720","12h"],["1440","1d"],["2880","2d"],["4320","3d"],["10080","1w"]].map(([value,label]) => <button key={value} type="button" aria-pressed={checkIntervalMinutes === value} onClick={() => { setCheckIntervalMinutes(value); setCustomInterval(""); }} className={`min-h-[43px] rounded-[12px] border-2 border-[#B8B4A2] text-[13px] font-extrabold ${checkIntervalMinutes === value ? "bg-[#F1EEDC] text-[#292619]" : "bg-[#211F18] text-[#B8B4A2]"}`}>{label}</button>)}
                <button type="button" aria-pressed={checkIntervalMinutes === "custom"} onClick={() => setCheckIntervalMinutes("custom")} className={`min-h-[43px] rounded-[12px] border-2 border-[#B8B4A2] text-[13px] font-extrabold ${checkIntervalMinutes === "custom" ? "bg-[#F1EEDC] text-[#292619]" : "bg-[#211F18] text-[#B8B4A2]"}`}>Custom</button>
              </div>
              {checkIntervalMinutes === "custom" && <input type="number" min="5" max="43200" value={customInterval} onChange={(event) => setCustomInterval(event.target.value)} placeholder="Custom minutes" className="h-[48px] w-full rounded-[13px] border-2 border-[#B8B4A2] bg-[#211F18] px-4 text-[14px] text-[#E8E2CE] outline-none" />}
            </section>
            <section className="space-y-3">
              <div className="w-fit rounded-md border-2 border-[#B8B4A2] bg-[#211F18]/80 px-3 py-1 text-[11px] font-extrabold uppercase tracking-[0.16em] text-[#E8E2CE]">Notifications</div>
              <div className="rounded-[19px] border-2 border-[#B8B4A2] bg-[#292619] px-4 py-2">
                {[
                  {key:"priceDrop",title:"Price Drop",subtitle:"Notify me when prices fall",Icon:TrendingDown,iconBg:"#78C99B"},
                  {key:"priceIncrease",title:"Price Increase",subtitle:"When price goes up",Icon:TrendingUp,iconBg:"#E98273"},
                  {key:"targetHit",title:"Target Hit",subtitle:"Set a target to get notified",Icon:Target,iconBg:"#D77BA7"},
                  {key:"significantChange",title:"Significant Change",subtitle:"Alert for changes over 5%",Icon:Activity,iconBg:"#73A8E8"},
                ].map(({key,title,subtitle,Icon,iconBg},index) => { const active = notificationOptions[key as keyof typeof notificationOptions]; return <div key={key} className={`flex min-h-[82px] items-center gap-3 ${index ? "border-t border-[#514B3B]" : ""}`}><div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-[11px] text-[#10130F]" style={{backgroundColor:iconBg}}><Icon className="h-5 w-5" /></div><div className="min-w-0 flex-1"><p className="text-[13px] font-extrabold text-[#E8E2CE]">{title}</p><p className="text-[11px] font-semibold text-[#A9A18E]">{subtitle}</p></div><button type="button" role="switch" aria-checked={active} aria-label={title} onClick={() => setNotificationOptions((previous) => ({...previous,[key as keyof typeof previous]:!previous[key as keyof typeof previous]}))} className={`relative h-[39px] w-[64px] shrink-0 rounded-full border-2 transition-colors ${active ? "border-[#39B967] bg-[#39B967]" : "border-[#5E5748] bg-[#090806]"}`}><span className={`absolute top-[3px] h-[29px] w-[29px] rounded-full bg-[#080806] shadow ${active ? "right-[3px]" : "left-[3px]"}`} /></button></div>; })}
              </div>
            </section>
            {metadataNotice && <p role="status" className="rounded-xl border border-[#B8B4A2] bg-[#211F18] px-3 py-2 text-[12px] leading-relaxed text-[#E8E2CE]">{metadataNotice}</p>}
            <button type="button" onClick={() => { if (checkIntervalMinutes === "custom") { const minutes = Number(customInterval); if (!Number.isInteger(minutes) || minutes < 5 || minutes > 43200) { setMetadataNotice("Enter a custom interval between 5 and 43200 minutes."); return; } } if (!editCurrentPrice.trim()) { setMetadataNotice("Enter the current product price."); return; } handleSaveProduct(checkIntervalMinutes === "custom" ? Number(customInterval) : Number(checkIntervalMinutes)); }} className="mt-1 min-h-[66px] w-full rounded-[17px] border-2 border-[#B8B4A2] bg-[#35A85C] text-[15px] font-extrabold uppercase tracking-wide text-[#07170B] shadow-[0_3px_0_rgba(0,0,0,0.3)]">Save Product</button>
          </main>
) : (
          <main className="flex flex-1 flex-col px-5 pt-3 pb-8">
            {loadingMetadata ? (
              <div className="flex flex-1 flex-col items-center justify-center text-center">
                <div className="h-9 w-9 animate-spin rounded-full border-[3px] border-[#D7B68E] border-t-[#471700]" />
                <p className="mt-4 text-[14px] font-semibold text-[#3E1C06]">Detecting product details…</p>
                <p className="mt-1 text-[12px] text-[#6B5745]">This may take a few seconds.</p>
              </div>
            ) : products.length === 0 ? (
              <div className="flex flex-1 items-center justify-center px-1">
                <section
                  aria-label="About Dropbuy"
                  className="w-full rounded-[22px] bg-[#111111] px-5 py-6 text-center shadow-[0_8px_24px_rgba(0,0,0,0.22)]"
                >
                  <h2 className="text-[19px] font-bold leading-snug tracking-tight text-white">
                    Smart Shopping Starts Here.
                  </h2>
                  <p className="mt-3 text-[13px] leading-relaxed text-[#E4E4E4]">
                    Add a product link and set your target price. When the product price drops to your target price, Dropbuy reminds you to buy the product.
                  </p>
                </section>
              </div>
            ) : (
              <div className="space-y-3">
                {products.map((product) => (
                  <article key={product.id} role="button" tabIndex={0} onClick={() => setSelectedProduct(product)} onKeyDown={(event) => { if (event.key === "Enter" || event.key === " ") { event.preventDefault(); setSelectedProduct(product); } }} className="cursor-pointer rounded-[22px] border-[2px] border-[#471700] bg-[#FEEBCC] p-3">
                    <div className="flex items-center gap-3">
                      <div className="flex h-[76px] w-[76px] shrink-0 items-center justify-center overflow-hidden rounded-xl bg-[#FADFB6]">
                        {product.imageUrl ? (
                          <img src={product.imageUrl} alt={product.title} className="h-full w-full object-contain" />
                        ) : (
                          <ShoppingBag className="h-8 w-8 text-[#8B735D]" />
                        )}
                      </div>
                      <div className="min-w-0 flex-1">
                        <h2 className="truncate text-[14px] font-semibold text-[#181411]">{product.title}</h2>
                        <p className="mt-1 truncate text-[11px] text-[#6B5745]">{getStoreName(product.url)}</p>
                        <div className="mt-2 flex min-w-0 items-center gap-3 whitespace-nowrap">
                          <p className="min-w-0 truncate text-[11px] font-semibold text-[#3E1C06]">
                            Now: {product.currentPrice ? `${product.currency ? product.currency + " " : ""}${product.currentPrice}` : "—"}
                          </p>
                          <p className="min-w-0 truncate text-[11px] font-bold text-[#3E1C06]">
                            Target: {product.currency ? `${product.currency} ` : ""}{product.targetPrice}
                          </p>
                        </div>
                      </div>
                    </div>
                  </article>
                ))}
              </div>
            )}
          </main>
        )}
      </div>

      {linkDialogOpen && (
        <div
          className="fixed inset-0 z-[100] flex items-end justify-center bg-black/60"
          onClick={(event) => {
            if (event.target === event.currentTarget) {
              setLinkDialogOpen(false);
              setProductLink("");
              setMetadataNotice("");
            }
          }}
        >
          <section
            role="dialog"
            aria-modal="true"
            aria-labelledby="dropbuy-link-title"
            className="w-full rounded-t-[28px] border-t border-[#75664D] bg-[#080807] px-5 pt-5 pb-[max(22px,env(safe-area-inset-bottom))] text-white shadow-[0_-12px_40px_rgba(0,0,0,0.45)] animate-in slide-in-from-bottom duration-300"
          >
            <div className="mx-auto mb-5 h-1.5 w-12 rounded-full bg-[#777064]" />
            <header className="mb-5 flex items-center justify-between">
              <h2 id="dropbuy-link-title" className="text-[18px] font-extrabold tracking-[0.12em] text-[#F4EBD0]">DROPBUY</h2>
              <button
                type="button"
                onClick={() => { setLinkDialogOpen(false); setProductLink(""); setMetadataNotice(""); }}
                aria-label="Close"
                className="flex h-9 w-9 items-center justify-center rounded-full border border-[#655C4B] text-[23px] leading-none text-white"
              >
                ×
              </button>
            </header>
            <div className="mx-auto w-full max-w-md">
              <h3 className="mb-2 text-[22px] font-bold text-[#F4EBD0]">Add a product link</h3>
              <p className="mb-5 text-[13px] leading-relaxed text-[#BEB7A5]">Add the product link from any shop.</p>
              <input
                autoFocus
                type="url"
                inputMode="url"
                value={productLink}
                onChange={(event) => { setProductLink(event.target.value); setMetadataNotice(""); }}
                onKeyDown={(event) => { if (event.key === "Enter") void handleConfirmLink(); }}
                placeholder="Enter product link here"
                aria-label="Product link"
                className="min-h-[54px] w-full rounded-xl border-2 border-[#B9AE91] bg-[#211F18] px-4 py-3 text-[14px] text-white outline-none placeholder:text-[#928A78] focus:border-[#F4EBD0]"
              />
              {metadataNotice && (
                <p role="alert" className="mt-3 text-[12px] text-[#F0A58D]">{metadataNotice}</p>
              )}
              <div className="mt-6 grid grid-cols-2 gap-3">
                <button
                  type="button"
                  onClick={() => { setLinkDialogOpen(false); setProductLink(""); setMetadataNotice(""); }}
                  className="min-h-[48px] rounded-xl border-2 border-[#B9AE91] bg-transparent px-4 text-[14px] font-bold text-[#F4EBD0]"
                >
                  CANCEL
                </button>
                <button
                  type="button"
                  onClick={() => void handleConfirmLink()}
                  disabled={!productLink.trim() || isOpeningPreview}
                  className="min-h-[48px] rounded-xl bg-[#35C65F] px-4 text-[14px] font-extrabold text-[#07170B] disabled:opacity-40"
                >
                  {isOpeningPreview ? "OPENING WEBSITE…" : "CONTINUE"}
                </button>
              </div>
            </div>
          </section>
        </div>
      )}
    </div>
  );
}
