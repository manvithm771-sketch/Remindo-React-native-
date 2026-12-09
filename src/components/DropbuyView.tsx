import { useEffect, useRef, useState } from "react";
import { ChevronLeft, Pencil, Plus, ShoppingBag } from "lucide-react";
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
  const [checkIntervalMinutes, setCheckIntervalMinutes] = useState("30");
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

  const handleSaveProduct = () => {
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
      ...(draft.currentPrice ? { currentPrice: draft.currentPrice } : {}),
      ...(draft.currency ? { currency: draft.currency } : {}),
      targetPrice: String(amount),
      checkIntervalMinutes: Number(checkIntervalMinutes),
      createdAt: Date.now(),
    };
    try {
      const next = DropbuyStore.add(saved);
      setProducts(next);
      setDraft(null);
      setTargetPrice("");
      setCheckIntervalMinutes("30");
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
          <main className="flex flex-1 flex-col px-5 pt-3 pb-8">
            <section className="space-y-3">
              <section className="space-y-2">
                <p className="text-[13px] font-extrabold uppercase tracking-[0.2em] text-[#D1CDBB]">Product Name</p>
                <div className="flex min-h-[154px] items-center gap-5 rounded-[30px] border-[3px] border-[#B8B4A2] bg-[#080704] px-5 py-5 shadow-[0_0_0_1px_rgba(184,180,162,0.18)]">
                  <Pencil className="h-9 w-9 shrink-0 text-[#D1CDBB]" />
                  <p className="min-w-0 break-words text-[22px] font-bold leading-[1.35] text-[#F1EEDC]">{draft.title}</p>
                </div>
              </section>
              <section className="space-y-2">
                <p className="text-[13px] font-extrabold uppercase tracking-[0.2em] text-[#D1CDBB]">Product URL</p>
                <div className="flex min-h-[104px] items-center gap-5 rounded-[30px] border-[3px] border-[#B8B4A2] bg-[#080704] px-5 py-5 shadow-[0_0_0_1px_rgba(184,180,162,0.18)]">
                  <ShoppingBag className="h-9 w-9 shrink-0 text-[#D1CDBB]" />
                  <a href={draft.url} target="_blank" rel="noreferrer" title={draft.url} className="min-w-0 flex-1 truncate text-[17px] font-semibold text-[#B8B4A2] no-underline">{draft.url}</a>
                </div>
              </section>
              <div className="rounded-2xl border-2 border-[#471700] bg-[#FEEBCC] p-3"><p className="mb-2 text-[11px] font-semibold uppercase tracking-wide text-[#795C3F]">Product image</p><div className="flex min-h-[150px] items-center justify-center overflow-hidden rounded-xl bg-[#FADFB6]">{activeDraftImage && !imageFailed ? <img src={activeDraftImage} alt={draft.title} onError={() => { if (draft.imageUrls && imageIndex + 1 < draft.imageUrls.length) setImageIndex((index) => index + 1); else setImageFailed(true); }} className="max-h-[220px] w-full object-contain" /> : <div className="flex flex-col items-center gap-2 py-8 text-[#8B735D]"><ShoppingBag className="h-10 w-10" /><span className="text-xs">Image not available</span></div>}</div></div>
              <div className="w-full rounded-[30px] border-[3px] border-[#B8B4A2] bg-[#292619] px-5 py-5 shadow-[0_0_0_1px_rgba(184,180,162,0.18)]"><p className="mb-3 text-[12px] font-bold uppercase tracking-[0.22em] text-[#D1CDBB]">Current Price</p><p className="break-words text-[42px] font-extrabold leading-none tracking-tight text-[#F1EEDC]">{draft.currentPrice ? `${draft.currency ? draft.currency + "" : "₹"}${draft.currentPrice}` : "Price not detected"}</p></div>
            <section className="mt-3">
              <label htmlFor="dropbuy-target-price" className="mb-2 block text-[14px] font-semibold text-[#3E1C06]">Target price</label>
              <input id="dropbuy-target-price" type="number" inputMode="decimal" min="0.01" step="0.01" value={targetPrice} onChange={(event) => setTargetPrice(event.target.value)} placeholder="Enter your target price" className="min-h-[54px] w-full rounded-2xl border-2 border-[#471700] bg-[#FEEBCC] px-4 text-[16px] font-semibold text-[#181411] placeholder:font-normal placeholder:text-[#8B735D] focus:outline-none focus:ring-2 focus:ring-[#A66B3D]/40" />
            </section>
            </section>
            <section className="mt-5">
              <p className="mb-2 text-[14px] font-semibold text-white">Check price every</p>
              <div className="grid grid-cols-5 gap-1.5">
                {[
                  { value: "5", label: "5 minutes" },
                  { value: "10", label: "10 minutes" },
                  { value: "20", label: "20 minutes" },
                  { value: "30", label: "30 minutes" },
                  { value: "45", label: "45 minutes" },
                  { value: "60", label: "1 hour" },
                  { value: "90", label: "1 hour 30 minutes" },
                  { value: "75", label: "1 hour 15 minutes" },
                  { value: "120", label: "2 hours" },
                  { value: "150", label: "2 hours 30 minutes" },
                ].map((option) => {
                  const selected = checkIntervalMinutes === option.value;
                  return (
                    <button
                      key={option.value}
                      type="button"
                      aria-pressed={selected}
                      onClick={() => setCheckIntervalMinutes(option.value)}
                      className={`min-h-[54px] rounded-lg border-2 border-[#471700] px-1 py-2 text-[10px] leading-tight font-semibold transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-white ${selected ? "bg-[#471700] text-white" : "bg-[#FEEBCC] text-[#181411]"}`}
                    >
                      {option.label}
                    </button>
                  );
                })}
              </div>
            </section>
            {metadataNotice && (
              <p role="status" className="mt-3 rounded-xl bg-[#FEEBCC] px-3 py-2 text-[12px] leading-relaxed text-[#70401F]">
                {metadataNotice}
              </p>
            )}

            <div className="mt-auto pt-6">
              <SwipeRightButton
                label="Add product"
                activeLabel="Adding..."
                doneLabel="Product added"
                delayMs={1000}
                onBeforeComplete={() => {
                  const amount = Number(targetPrice.replace(/,/g, "").trim());
                  if (!Number.isFinite(amount) || amount <= 0) {
                    setMetadataNotice("");
                    return false;
                  }
                  setMetadataNotice("");
                  return true;
                }}
                onComplete={handleSaveProduct}
              />
            </div>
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
