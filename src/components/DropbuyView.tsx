import { useEffect, useState } from "react";
import { ChevronLeft, Link2, Plus, ShoppingBag, Trash2, X } from "lucide-react";
import { DropbuyStore } from "../services/storage";
import type { DropbuyProduct } from "../services/storage";

interface DropbuyViewProps {
  onBack: () => void;
}

interface ProductMetadataResult {
  requestId: string;
  ok: boolean;
  title?: string;
  imageUrl?: string;
  currentPrice?: string;
  currency?: string;
  finalUrl?: string;
  error?: string;
}

interface ProductDraft {
  url: string;
  title: string;
  imageUrl?: string;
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
    return new URL(url).hostname.replace(/^www\./, "");
  } catch {
    return "Product website";
  }
}

function requestProductMetadata(url: string): Promise<ProductMetadataResult> {
  const bridge = window.RemindoNative?.fetchProductMetadata;
  if (!bridge) {
    return Promise.resolve({
      requestId: "",
      ok: false,
      error: "Automatic product details are available in the Android app.",
    });
  }

  const requestId = createId();
  return new Promise((resolve, reject) => {
    let timeoutId = 0;
    const finish = (callback: () => void) => {
      window.clearTimeout(timeoutId);
      window.removeEventListener("remindo-product-metadata", handleResult);
      callback();
    };
    const handleResult = (event: Event) => {
      const detail = (event as CustomEvent<ProductMetadataResult>).detail;
      if (!detail || detail.requestId !== requestId) return;
      finish(() => {
        if (detail.ok) resolve(detail);
        else reject(new Error(detail.error || "Product details could not be detected."));
      });
    };

    window.addEventListener("remindo-product-metadata", handleResult);
    timeoutId = window.setTimeout(() => {
      finish(() => reject(new Error("Product page took too long to respond.")));
    }, 14000);

    try {
      if (!bridge(url, requestId)) {
        finish(() => reject(new Error("Could not start product detection.")));
      }
    } catch (error) {
      finish(() => reject(error instanceof Error ? error : new Error("Product detection failed.")));
    }
  });
}

export function DropbuyView({ onBack }: DropbuyViewProps) {
  const [products, setProducts] = useState<DropbuyProduct[]>(() => DropbuyStore.all());
  const [linkDialogOpen, setLinkDialogOpen] = useState(false);
  const [productLink, setProductLink] = useState("");
  const [loadingMetadata, setLoadingMetadata] = useState(false);
  const [draft, setDraft] = useState<ProductDraft | null>(null);
  const [targetPrice, setTargetPrice] = useState("");
  const [checkIntervalMinutes, setCheckIntervalMinutes] = useState("30");
  const [metadataNotice, setMetadataNotice] = useState("");
  const [imageFailed, setImageFailed] = useState(false);
  const [selectedProduct, setSelectedProduct] = useState<DropbuyProduct | null>(null);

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

  const handleConfirmLink = async () => {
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

    setLinkDialogOpen(false);
    setLoadingMetadata(true);
    setMetadataNotice("");
    setImageFailed(false);

    try {
      const metadata = await requestProductMetadata(parsed.toString());
      setDraft({
        url: metadata.finalUrl || parsed.toString(),
        title: metadata.title?.trim() || getStoreName(parsed.toString()),
        imageUrl: metadata.imageUrl,
        currentPrice: metadata.currentPrice,
        currency: metadata.currency,
      });
      if (!metadata.imageUrl || !metadata.currentPrice) {
        setMetadataNotice("Some product details were not available from this website. Check the details before saving.");
      }
    } catch {
      setDraft({
        url: parsed.toString(),
        title: getStoreName(parsed.toString()),
      });
      setMetadataNotice("The website did not provide product details automatically. You can still set a target price and save the link.");
    } finally {
      setLoadingMetadata(false);
      setProductLink("");
    }
  };

  const handleSaveProduct = () => {
    const amount = Number(targetPrice.replace(/,/g, "").trim());
    if (!draft || !Number.isFinite(amount) || amount <= 0) {
      setMetadataNotice("Enter a valid target price greater than zero.");
      return;
    }

    const saved: DropbuyProduct = {
      id: createId(),
      url: draft.url,
      title: draft.title,
      ...(draft.imageUrl ? { imageUrl: draft.imageUrl } : {}),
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
    } catch (error) {
      setMetadataNotice(
        error instanceof Error ? error.message : "Unable to add this product. Please try again."
      );
    }
  };

  const handleDeleteProduct = (id: string) => {
    const next = DropbuyStore.delete(id);
    setProducts(next);
  };

  return (
    <div className="flex min-h-screen flex-col text-[#1E2523]" style={{ backgroundColor: "#FADFB6" }}>
      <div className="mx-auto flex w-full max-w-md flex-1 flex-col">
        <header className="relative flex items-center justify-center px-5 pt-6 pb-4">
          <button
            type="button"
            onClick={draft ? () => { setDraft(null); setTargetPrice(""); setMetadataNotice(""); } : selectedProduct ? () => setSelectedProduct(null) : onBack}
            aria-label="Back"
            className="absolute left-1 flex h-11 w-11 items-center justify-center rounded-xl text-[#2A3330] transition-colors hover:bg-black/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#471700]"
          >
            <ChevronLeft className="h-6 w-6" />
          </button>
          <h1 className="text-[18px] font-semibold tracking-tight text-[#1E2523]">
            {draft ? "Set target price" : selectedProduct ? "Product details" : "Dropbuy"}
          </h1>
          {!draft && !selectedProduct && (
            <button
              type="button"
              aria-label="Add Dropbuy"
              onClick={() => { setProductLink(""); setMetadataNotice(""); setLinkDialogOpen(true); }}
              className="absolute right-5 flex h-12 w-12 shrink-0 items-center justify-center rounded-full bg-[#B95B1F] text-white shadow-xs transition-transform duration-150 hover:opacity-95 active:scale-95 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#19191D]"
            >
              <Plus className="h-6 w-6 stroke-[2.5]" />
            </button>
          )}
        </header>

        {selectedProduct ? (\n          <main className="flex flex-1 flex-col gap-4 px-5 pt-3 pb-8">\n            <section className="grid grid-cols-2 gap-3">\n              <div className="rounded-2xl border-2 border-[#471700] bg-[#FEEBCC] p-4 shadow-[2px_3px_0_#471700]">\n                <p className="mb-1 text-[11px] font-semibold uppercase tracking-wide text-[#795C3F]">Current price</p>\n                <p className="break-words text-[18px] font-bold text-[#181411]">{selectedProduct.currentPrice ? `${selectedProduct.currency ? selectedProduct.currency + " " : ""}${selectedProduct.currentPrice}` : "Not available"}</p>\n              </div>\n              <div className="rounded-2xl border-2 border-[#471700] bg-[#FEEBCC] p-4 shadow-[2px_3px_0_#471700]">\n                <p className="mb-1 text-[11px] font-semibold uppercase tracking-wide text-[#795C3F]">Target price</p>\n                <p className="break-words text-[18px] font-bold text-[#181411]">{selectedProduct.currency ? `${selectedProduct.currency} ` : ""}{selectedProduct.targetPrice}</p>\n              </div>\n            </section>\n            <section className="rounded-2xl border-2 border-[#471700] bg-[#FEEBCC] p-3 shadow-[2px_3px_0_#471700]">\n              <p className="mb-2 text-[11px] font-semibold uppercase tracking-wide text-[#795C3F]">Product image</p>\n              <div className="flex min-h-[190px] items-center justify-center overflow-hidden rounded-xl bg-[#FADFB6]">\n                {selectedProduct.imageUrl ? <img src={selectedProduct.imageUrl} alt={selectedProduct.title} className="max-h-[280px] w-full object-contain" /> : <div className="flex flex-col items-center gap-2 py-8 text-[#8B735D]"><ShoppingBag className="h-10 w-10" /><span className="text-xs">Image not available</span></div>}\n              </div>\n            </section>\n            <section className="space-y-3 rounded-2xl border-2 border-[#471700] bg-[#FEEBCC] p-4 shadow-[2px_3px_0_#471700]">\n              <h2 className="text-[11px] font-semibold uppercase tracking-wide text-[#795C3F]">Product details</h2>\n              <div><p className="text-[11px] text-[#795C3F]">Product name</p><p className="break-words text-[14px] font-semibold text-[#181411]">{selectedProduct.title}</p></div>\n              <div><p className="text-[11px] text-[#795C3F]">Product link</p><a href={selectedProduct.url} target="_blank" rel="noreferrer" className="break-all text-[12px] text-[#70401F] underline">{selectedProduct.url}</a></div>\n              <div><p className="text-[11px] text-[#795C3F]">Store</p><p className="text-[13px] font-medium text-[#181411]">{getStoreName(selectedProduct.url)}</p></div>\n              <div><p className="text-[11px] text-[#795C3F]">Price check interval</p><p className="text-[13px] font-medium text-[#181411]">{selectedProduct.checkIntervalMinutes ? (selectedProduct.checkIntervalMinutes < 60 ? `${selectedProduct.checkIntervalMinutes} minutes` : selectedProduct.checkIntervalMinutes === 60 ? "1 hour" : selectedProduct.checkIntervalMinutes === 90 ? "1.5 hours" : "2 hours") : "6 hours"}</p></div>\n            </section>\n            <section className="rounded-2xl border-2 border-[#471700] bg-[#FEEBCC] p-4 shadow-[2px_3px_0_#471700]">\n              <p className="mb-1 text-[11px] font-semibold uppercase tracking-wide text-[#795C3F]">Last checked time</p>\n              <p className="text-[14px] font-semibold text-[#181411]">{selectedProduct.lastCheckedAt ? new Date(selectedProduct.lastCheckedAt).toLocaleString() : "Waiting for first price check"}</p>\n              {selectedProduct.lastCheckError && <p className="mt-2 text-[12px] leading-relaxed text-[#A33B26]">{selectedProduct.lastCheckError}</p>}\n              {selectedProduct.alerted && <p className="mt-2 text-[12px] font-semibold text-[#28623C]">Target reached · Reminder call requested</p>}\n            </section>\n          </main>\n        ) : draft ? (
          <main className="flex flex-1 flex-col px-5 pt-3 pb-8">
            <section className="space-y-3">
              <div className="rounded-2xl border-2 border-[#471700] bg-[#FEEBCC] p-4 shadow-[2px_3px_0_#471700]"><p className="mb-1 text-[11px] font-semibold uppercase tracking-wide text-[#795C3F]">Product name</p><p className="break-words text-[15px] font-semibold text-[#181411]">{draft.title}</p></div>
              <div className="rounded-2xl border-2 border-[#471700] bg-[#FEEBCC] p-4 shadow-[2px_3px_0_#471700]"><p className="mb-1 text-[11px] font-semibold uppercase tracking-wide text-[#795C3F]">Product link</p><a href={draft.url} target="_blank" rel="noreferrer" className="break-all text-[13px] text-[#70401F] underline">{draft.url}</a></div>
              <div className="rounded-2xl border-2 border-[#471700] bg-[#FEEBCC] p-3 shadow-[2px_3px_0_#471700]"><p className="mb-2 text-[11px] font-semibold uppercase tracking-wide text-[#795C3F]">Product image</p><div className="flex min-h-[150px] items-center justify-center overflow-hidden rounded-xl bg-[#FADFB6]">{draft.imageUrl && !imageFailed ? <img src={draft.imageUrl} alt={draft.title} onError={() => setImageFailed(true)} className="max-h-[220px] w-full object-contain" /> : <div className="flex flex-col items-center gap-2 py-8 text-[#8B735D]"><ShoppingBag className="h-10 w-10" /><span className="text-xs">Image not available</span></div>}</div></div>
              <div className="rounded-2xl border-2 border-[#471700] bg-[#FEEBCC] p-4 shadow-[2px_3px_0_#471700]"><p className="mb-1 text-[11px] font-semibold uppercase tracking-wide text-[#795C3F]">Current price</p><p className="text-[17px] font-bold text-[#181411]">{draft.currentPrice ? `${draft.currency ? draft.currency + " " : ""}${draft.currentPrice}` : "Price not detected"}</p></div>
            </section>
            <section className="mt-5">
              <label htmlFor="dropbuy-check-interval" className="mb-2 block text-[14px] font-semibold text-[#3E1C06]">Check price every</label>
              <select id="dropbuy-check-interval" value={checkIntervalMinutes} onChange={(event) => setCheckIntervalMinutes(event.target.value)} className="min-h-[52px] w-full rounded-2xl border-2 border-[#471700] bg-[#FEEBCC] px-4 text-[15px] font-semibold text-[#181411] focus:outline-none focus:ring-2 focus:ring-[#A66B3D]/40">
                <option value="10">10 minutes</option><option value="15">15 minutes</option><option value="30">30 minutes</option><option value="45">45 minutes</option><option value="60">1 hour</option><option value="90">1.5 hours</option><option value="120">2 hours</option>
              </select><p className="mt-1 text-[11px] leading-relaxed text-[#6B5745]">Android may delay background checks because of battery and network restrictions.</p>
            </section>
            <section className="mt-5">
              <label htmlFor="dropbuy-target-price" className="mb-2 block text-[14px] font-semibold text-[#3E1C06]">Target price</label>
              <input id="dropbuy-target-price" type="number" inputMode="decimal" min="0.01" step="0.01" value={targetPrice} onChange={(event) => setTargetPrice(event.target.value)} placeholder="Enter your target price" className="min-h-[54px] w-full rounded-2xl border-2 border-[#471700] bg-[#FEEBCC] px-4 text-[16px] font-semibold text-[#181411] placeholder:font-normal placeholder:text-[#8B735D] focus:outline-none focus:ring-2 focus:ring-[#A66B3D]/40" />
            </section>
            {metadataNotice && (
              <p role="status" className="mt-3 rounded-xl bg-[#FEEBCC] px-3 py-2 text-[12px] leading-relaxed text-[#70401F]">
                {metadataNotice}
              </p>
            )}

            <button
              type="button"
              onClick={handleSaveProduct}
              disabled={!targetPrice.trim()}
              className="mt-auto min-h-[52px] rounded-full bg-[#471700] px-5 py-3 text-[15px] font-semibold text-white shadow-sm transition-opacity disabled:cursor-not-allowed disabled:opacity-40"
            >
              Add product
            </button>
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
              <div className="flex flex-1 flex-col items-center justify-center px-6 text-center">
                <div className="flex h-[88px] w-[88px] items-center justify-center rounded-full bg-[#FEEBCC]">
                  <ShoppingBag className="h-10 w-10 text-[#8B735D]" />
                </div>
                <h2 className="mt-5 text-[16px] font-semibold text-[#3E1C06]">No products added</h2>
                <p className="mt-2 text-[13px] leading-relaxed text-[#6B5745]">
                  Tap + to add a product link and set the price you want.
                </p>
              </div>
            ) : (
              <div className="space-y-3">
                {products.map((product) => (
                  <article key={product.id} role="button" tabIndex={0} onClick={() => setSelectedProduct(product)} onKeyDown={(event) => { if (event.key === "Enter" || event.key === " ") { event.preventDefault(); setSelectedProduct(product); } }} className="cursor-pointer rounded-[22px] border-[2px] border-[#471700] bg-[#FEEBCC] p-3 shadow-[3px_4px_0_#471700]">
                    <div className="flex items-center gap-3">
                      <div className="flex h-[76px] w-[76px] shrink-0 items-center justify-center overflow-hidden rounded-xl bg-[#FADFB6]">
                        {product.imageUrl ? (
                          <img src={product.imageUrl} alt={product.title} className="h-full w-full object-contain" />
                        ) : (
                          <ShoppingBag className="h-8 w-8 text-[#8B735D]" />
                        )}
                      </div>
                      <div className="min-w-0 flex-1">
                        <h2 className="line-clamp-2 text-[14px] font-semibold text-[#181411]">{product.title}</h2>
                        <p className="mt-1 truncate text-[11px] text-[#6B5745]">{getStoreName(product.url)}</p>
                        {product.currentPrice && (
                          <p className="mt-1 text-[12px] text-[#3E1C06]">
                            Current: {product.currency ? `${product.currency} ` : ""}{product.currentPrice}
                          </p>
                        )}
                        <p className="mt-1 text-[12px] font-bold text-[#3E1C06]">Target: {product.targetPrice}{product.currency ? ` ${product.currency}` : ""}</p>
                      </div>
                      <button
                        type="button"
                        onClick={(event) => { event.stopPropagation(); handleDeleteProduct(product.id); }}
                        aria-label={`Remove ${product.title}`}
                        className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full text-[#70401F] hover:bg-black/5"
                      >
                        <Trash2 className="h-4 w-4" />
                      </button>
                    </div>
                    <div className="mt-3 border-t border-[#D8B98F] pt-2">
                      {product.alerted ? (
                        <p className="text-[11px] font-semibold text-[#28623C]">
                          Target reached · Reminder call requested
                        </p>
                      ) : (
                        <p className="text-[11px] font-medium text-[#795C3F]">
                          {product.lastCheckedAt
                            ? `Last checked: ${new Date(product.lastCheckedAt).toLocaleString()}`
                            : "Waiting for first price check"}
                        </p>
                      )}
                      {product.lastCheckError && !product.alerted && (
                        <p className="mt-1 text-[11px] leading-snug text-[#A33B26]">
                          {product.lastCheckError}
                        </p>
                      )}
                      {!product.alerted && (
                        <p className="mt-1 text-[10px] leading-snug text-[#795C3F]">
                          Checks every {product.checkIntervalMinutes ? (product.checkIntervalMinutes < 60 ? `${product.checkIntervalMinutes} minutes` : product.checkIntervalMinutes === 60 ? "1 hour" : product.checkIntervalMinutes === 90 ? "1.5 hours" : "2 hours") : "6 hours"} when internet is available. Android may delay checks.
                        </p>
                      )}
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
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/40 px-5"
          onMouseDown={(event) => {
            if (event.target === event.currentTarget) setLinkDialogOpen(false);
          }}
        >
          <section
            role="dialog"
            aria-modal="true"
            aria-labelledby="dropbuy-link-title"
            className="w-full max-w-sm rounded-[26px] border-2 border-[#471700] bg-[#FEEBCC] p-5 shadow-[4px_5px_0_#471700]"
          >
            <div className="mb-4 flex items-center justify-between">
              <h2 id="dropbuy-link-title" className="text-[17px] font-semibold text-[#3E1C06]">Add product link</h2>
              <button
                type="button"
                onClick={() => setLinkDialogOpen(false)}
                aria-label="Close"
                className="flex h-8 w-8 items-center justify-center rounded-full text-[#70401F] hover:bg-black/5"
              >
                <X className="h-4 w-4" />
              </button>
            </div>
            <div className="flex min-h-[50px] items-center gap-2 rounded-xl border-2 border-[#D8B98F] bg-white/70 px-3">
              <Link2 className="h-4 w-4 shrink-0 text-[#8B735D]" />
              <input
                autoFocus
                type="url"
                inputMode="url"
                value={productLink}
                onChange={(event) => { setProductLink(event.target.value); setMetadataNotice(""); }}
                onKeyDown={(event) => { if (event.key === "Enter") void handleConfirmLink(); }}
                placeholder="Paste product link here"
                aria-label="Product link"
                className="min-w-0 flex-1 bg-transparent py-3 text-[14px] text-[#181411] outline-none placeholder:text-[#8B735D]"
              />
            </div>
            {metadataNotice && (
              <p role="alert" className="mt-2 text-[12px] text-[#A33B26]">{metadataNotice}</p>
            )}
            <div className="mt-5 grid grid-cols-2 gap-3">
              <button
                type="button"
                onClick={() => { setLinkDialogOpen(false); setProductLink(""); setMetadataNotice(""); }}
                className="min-h-[44px] rounded-full border-2 border-[#471700] bg-transparent px-4 text-[14px] font-semibold text-[#471700]"
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={() => void handleConfirmLink()}
                disabled={!productLink.trim()}
                className="min-h-[44px] rounded-full bg-[#471700] px-4 text-[14px] font-semibold text-white disabled:opacity-40"
              >
                Confirm
              </button>
            </div>
          </section>
        </div>
      )}
    </div>
  );
}
