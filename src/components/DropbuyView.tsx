import { useEffect, useRef, useState } from "react";
import { ArrowRight, Check, ChevronLeft, ExternalLink, MoreVertical, Plus, Share2, ShoppingBag, Trash2, ChevronRight } from "lucide-react";
import { DropbuyStore } from "../services/storage";
import type { DropbuyProduct } from "../services/storage";
import { triggerTapHaptic, triggerAddSuccessHaptic } from "../services/soundEffects";

interface DropbuyViewProps {
  onBack: () => void;
}

interface ProductPreviewResult {
  requestId: string;
  cancelled: boolean;
  title?: string;
  shopName?: string;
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
  shopName?: string;
  imageUrl?: string;
  imageUrls?: string[];
  currentPrice?: string;
  currency?: string;
}


function formatHistoryPrice(value: string): string {
  const amount = Number(value);
  if (!Number.isFinite(amount)) return value;
  return new Intl.NumberFormat("en-IN", { maximumFractionDigits: 2 }).format(amount);
}

function formatCheckInterval(minutes?: number): string {
  if (!Number.isFinite(minutes) || !minutes || minutes <= 0) return "Not set";
  if (minutes < 60) return `${minutes} min`;
  if (minutes % 60 === 0) return minutes === 60 ? "1h" : `${minutes / 60}h`;
  const hours = Math.floor(minutes / 60);
  const remainingMinutes = minutes % 60;
  return hours > 0 ? `${hours} h ${remainingMinutes} min` : `${remainingMinutes} min`;
}

function formatHistoryTime(timestamp: number, showDate: boolean): string {
  const date = new Date(timestamp);
  return showDate
    ? date.toLocaleDateString([], { day: "2-digit", month: "short" })
    : date.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", hour12: false });
}

function createId(): string {
  return typeof crypto !== "undefined" && typeof crypto.randomUUID === "function"
    ? crypto.randomUUID()
    : `dropbuy-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
}

function extractFirstHttpUrl(text: string): string | null {
  // Shared product messages often include greetings, item numbers and labels
  // before the actual URL. Scan the complete pasted text instead of parsing
  // the entire message as if it were a URL.
  const candidates = text.match(/https?:\/\/[^\s<>"']+/gi) || [];
  for (const candidate of candidates) {
    const cleaned = candidate.replace(/[),.;!?\]}]+$/g, "");
    try {
      const parsed = new URL(cleaned);
      if ((parsed.protocol === "https:" || parsed.protocol === "http:") && parsed.hostname.includes(".")) {
        return parsed.toString();
      }
    } catch {
      // Ignore malformed URL candidates and continue scanning the pasted text.
    }
  }
  return null;
}

function getStoreName(url: string): string {
  try {
    const hostname = new URL(url).hostname.toLowerCase().replace(/^www\./, "");
    const knownStores: Array<[string, string]> = [
      ["amazon.", "Amazon"],
      ["flipkart.", "Flipkart"],
      ["myntra.", "Myntra"],
      ["meesho.", "Meesho"],
      ["ajio.", "AJIO"],
      ["nykaa.", "Nykaa"],
      ["tatacliq.", "Tata CLiQ"],
      ["jiomart.", "JioMart"],
      ["croma.", "Croma"],
      ["reliancedigital.", "Reliance Digital"],
      ["shopsy.", "Shopsy"],
      ["snapdeal.", "Snapdeal"],
      ["ebay.", "eBay"],
      ["etsy.", "Etsy"],
      ["walmart.", "Walmart"],
      ["target.", "Target"],
      ["bestbuy.", "Best Buy"],
      ["aliexpress.", "AliExpress"],
    ];
    const match = knownStores.find(([domain]) => hostname.includes(domain));
    if (match) return match[1];
    const parts = hostname.split(".");
    return parts.length > 1 ? parts[parts.length - 2].replace(/[-_]/g, " ").replace(/\b\w/g, (letter) => letter.toUpperCase()) : hostname;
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
  const [checkIntervalMinutes, setCheckIntervalMinutes] = useState("");
  const [editCurrentPrice, setEditCurrentPrice] = useState("");
  const [currencyCode, setCurrencyCode] = useState("INR");
  const currencySymbol = (() => {
    const knownSymbols: Record<string, string> = { INR: "₹", USD: "$", EUR: "€", GBP: "£", JPY: "¥", CNY: "¥", AUD: "A$", CAD: "C$", SGD: "S$", AED: "د.إ", SAR: "﷼" };
    if (knownSymbols[currencyCode]) return knownSymbols[currencyCode];
    if (/^[₹$€£¥]$/.test(currencyCode)) return currencyCode;
    try {
      return new Intl.NumberFormat("en", { style: "currency", currency: currencyCode }).formatToParts(0).find((part) => part.type === "currency")?.value || "₹";
    } catch {
      return "₹";
    }
  })();
  const [metadataNotice, setMetadataNotice] = useState("");
  const [imageFailed, setImageFailed] = useState(false);
  const [imageIndex, setImageIndex] = useState(0);
  const activeDraftImage = draft?.imageUrls?.[imageIndex] || draft?.imageUrl;
  const [selectedProduct, setSelectedProduct] = useState<DropbuyProduct | null>(null);
  const [productActionsOpen, setProductActionsOpen] = useState(false);
  const [addSlideStatus, setAddSlideStatus] = useState<"idle" | "waiting" | "added">("idle");
  const [addSlideDragging, setAddSlideDragging] = useState(false);
  const [addSlideX, setAddSlideX] = useState(0);
  const [addSlideProgress, setAddSlideProgress] = useState(0);
  const addSlideTrackRef = useRef<HTMLDivElement>(null);
  const addSlideStartXRef = useRef(0);
  const addSlideStartDragXRef = useRef(0);
  const addSlideTimerRef = useRef<number | null>(null);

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
        title: result.title?.trim() || "",
        shopName: result.shopName?.trim() || getStoreName(result.url || productLink.trim()),
        imageUrl: result.imageUrl || result.imageUrls?.[0] || undefined,
        imageUrls: result.imageUrls?.filter((url) => typeof url === "string" && url.trim()) || undefined,
        currentPrice: result.currentPrice?.replace(/[^0-9.,]/g, "").replace(/,/g, "") || undefined,
        currency: result.currency || (result.currentPrice?.includes("₹") ? "₹" : undefined),
      };
      setDraft(nextDraft);
      setEditCurrentPrice(nextDraft.currentPrice || "");
      setCurrencyCode(nextDraft.currency === "₹" ? "INR" : nextDraft.currency || "INR");
      setTargetPrice("");
      setMetadataNotice(!nextDraft.title ? "The exact product name could not be verified from this shop. Enter the product's actual name in the Product Name field." : nextDraft.currentPrice ? "" : "Select a product price in the website preview before confirming, or enter the current price manually if needed.");
      setImageFailed(false);
      setImageIndex(0);
      setProductLink("");
    };
    window.addEventListener("remindo-product-preview-result", handlePreviewResult);
    return () => window.removeEventListener("remindo-product-preview-result", handlePreviewResult);
  }, [previewRequestId, productLink]);

  useEffect(() => {
    const refreshProducts = () => {
      const latest = DropbuyStore.all();
      setProducts(latest);
      setSelectedProduct((current) => current ? latest.find((item) => item.id === current.id) ?? current : null);
    };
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

  useEffect(() => {
    if (!selectedProduct) return;
    const refreshSelectedProduct = () => {
      const latest = DropbuyStore.all().find((item) => item.id === selectedProduct.id);
      if (latest) setSelectedProduct(latest);
      setProducts(DropbuyStore.all());
    };
    const intervalId = window.setInterval(refreshSelectedProduct, 10000);
    return () => window.clearInterval(intervalId);
  }, [selectedProduct?.id]);

  const handleOpenProductLink = () => {
    if (!selectedProduct) return;
    const rawUrl = selectedProduct.url.trim();
    let parsedUrl: URL;
    try {
      parsedUrl = new URL(rawUrl);
      if (parsedUrl.protocol !== "https:" && parsedUrl.protocol !== "http:") throw new Error("Unsupported URL");
    } catch {
      window.alert("This product link is invalid.");
      return;
    }
    setProductActionsOpen(false);
    const nativeBridge = window.RemindoNative as typeof window.RemindoNative & { openExternalLink?: (url: string) => boolean };
    if (typeof nativeBridge?.openExternalLink === "function") {
      const opened = nativeBridge.openExternalLink(parsedUrl.toString());
      if (!opened) window.alert("Unable to open this product link on your device.");
      return;
    }
    window.location.assign(parsedUrl.toString());
  };

  const handleShareProduct = async () => {
    if (!selectedProduct) return;
    setProductActionsOpen(false);
    const shareText = selectedProduct.title + "\\n" + selectedProduct.url;
    const nativeBridge = window.RemindoNative as typeof window.RemindoNative & { shareProduct?: (title: string, text: string, url: string) => boolean };
    if (typeof nativeBridge?.shareProduct === "function") {
      nativeBridge.shareProduct(selectedProduct.title, shareText, selectedProduct.url);
      return;
    }
    try {
      if (navigator.share) await navigator.share({ title: selectedProduct.title, text: selectedProduct.title, url: selectedProduct.url });
      else if (navigator.clipboard?.writeText) { await navigator.clipboard.writeText(shareText); window.alert("Product link copied. You can share it from your device."); }
      else window.prompt("Copy this product link to share:", selectedProduct.url);
    } catch (error) {
      if (!(error instanceof DOMException && error.name === "AbortError")) window.alert("Unable to share this product right now.");
    }
  };

  const handleDeleteProduct = () => {
    if (!selectedProduct) return;
    try {
      const next = DropbuyStore.delete(selectedProduct.id);
      setProducts(next);
      setSelectedProduct(null);
      setProductActionsOpen(false);
    } catch (error) {
      window.alert(error instanceof Error ? error.message : "Unable to delete this product.");
    }
  };

  const handleConfirmLink = () => {
    // Accept a plain URL or a full share message containing a URL anywhere
    // between its first and last characters (for example, Myntra share text).
    const extractedUrl = extractFirstHttpUrl(productLink);
    if (!extractedUrl) {
      setMetadataNotice("No valid product link found. Paste the product URL or the complete shared message.");
      return;
    }
    let parsed: URL;
    try {
      parsed = new URL(extractedUrl);
    } catch {
      setMetadataNotice("No valid product link found. Check the shared message and try again.");
      return;
    }
    if ((parsed.protocol !== "https:" && parsed.protocol !== "http:") || !parsed.hostname) {
      setMetadataNotice("No valid product link found. Use an http or https product URL.");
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

  const getAddSlideMaxX = () => Math.max(0, (addSlideTrackRef.current?.clientWidth ?? 0) - 58);

  const resetAddSlide = () => {
    setAddSlideDragging(false);
    setAddSlideX(0);
    setAddSlideProgress(0);
    setAddSlideStatus("idle");
  };

  const completeAddSlide = () => {
    if (!checkIntervalMinutes) {
      setMetadataNotice("Select a price check interval.");
      resetAddSlide();
      return;
    }
    if (!editCurrentPrice.trim()) {
      setMetadataNotice("Enter the current product price.");
      resetAddSlide();
      return;
    }
    const targetAmount = Number(targetPrice.replace(/,/g, "").trim());
    if (!Number.isFinite(targetAmount) || targetAmount <= 0) {
      setMetadataNotice("Enter a valid target price.");
      resetAddSlide();
      return;
    }
    setAddSlideDragging(false);
    setAddSlideX(getAddSlideMaxX());
    setAddSlideProgress(1);
    setAddSlideStatus("waiting");
    triggerAddSuccessHaptic();
    addSlideTimerRef.current = window.setTimeout(() => {
      setAddSlideStatus("added");
      addSlideTimerRef.current = window.setTimeout(() => {
        handleSaveProduct(Number(checkIntervalMinutes));
        resetAddSlide();
      }, 550);
    }, 650);
  };

  const handleAddSlidePointerDown = (event: React.PointerEvent<HTMLDivElement>) => {
    if (addSlideStatus !== "idle") return;
    event.currentTarget.setPointerCapture(event.pointerId);
    addSlideStartXRef.current = event.clientX;
    addSlideStartDragXRef.current = addSlideX;
    setAddSlideDragging(true);
  };

  const handleAddSlidePointerMove = (event: React.PointerEvent<HTMLDivElement>) => {
    if (!addSlideDragging || addSlideStatus !== "idle") return;
    const maxX = getAddSlideMaxX();
    if (maxX <= 0) return;
    const nextX = Math.max(0, Math.min(maxX, addSlideStartDragXRef.current + event.clientX - addSlideStartXRef.current));
    setAddSlideX(nextX);
    setAddSlideProgress(nextX / maxX);
  };

  const handleAddSlidePointerEnd = (event: React.PointerEvent<HTMLDivElement>) => {
    if (!addSlideDragging || addSlideStatus !== "idle") return;
    const maxX = getAddSlideMaxX();
    const finalX = maxX > 0
      ? Math.max(0, Math.min(maxX, addSlideStartDragXRef.current + event.clientX - addSlideStartXRef.current))
      : 0;
    if (maxX > 0 && finalX >= maxX - 4) {
      setAddSlideX(maxX);
      setAddSlideProgress(1);
      completeAddSlide();
    } else {
      setAddSlideDragging(false);
      setAddSlideX(0);
      setAddSlideProgress(0);
    }
  };

  const handleAddSlidePointerCancel = () => {
    if (addSlideStatus !== "idle") return;
    setAddSlideDragging(false);
    setAddSlideX(0);
    setAddSlideProgress(0);
  };

  const handleSaveProduct = (intervalOverride?: number) => {
    const amount = Number(targetPrice.replace(/,/g, "").trim());
    if (!draft || !Number.isFinite(amount) || amount <= 0) {
      setMetadataNotice("");
      return;
    }

    const createdAt = Date.now();
    const addedPrice = editCurrentPrice.replace(/,/g, "").trim();
    const saved: DropbuyProduct = {
      id: createId(),
      url: draft.url,
      title: draft.title,
      ...(draft.shopName ? { storeName: draft.shopName } : {}),
      ...(activeDraftImage && !imageFailed ? { imageUrl: activeDraftImage } : {}),
      ...(addedPrice ? { addedPrice, currentPrice: addedPrice } : {}),
      currency: currencyCode,
      targetPrice: String(amount),
      checkIntervalMinutes: intervalOverride ?? Number(checkIntervalMinutes),
      createdAt,
      ...(addedPrice ? { priceHistory: [{ price: addedPrice, timestamp: createdAt, currency: currencyCode }] } : {}),
    };
    try {
      const next = DropbuyStore.add(saved);
      setProducts(next);
      setDraft(null);
      setTargetPrice("");
      setCheckIntervalMinutes("");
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
    <div className={`${draft ? "bg-black text-white add-product-universe-bg" : selectedProduct ? "bg-black text-white" : "dropbuy-silent-universe text-[#1E2523]"} black-universe-dust-bg flex min-h-screen flex-col`}>
      <div className="mx-auto flex w-full max-w-md flex-1 flex-col">
        <header className="relative flex items-center justify-center px-5 pt-6 pb-4">
          <button
            type="button"
            onClick={draft ? () => { setDraft(null); setTargetPrice(""); setMetadataNotice(""); } : selectedProduct ? () => setSelectedProduct(null) : onBack}
            aria-label="Back"
            className="absolute left-1 flex h-11 w-11 items-center justify-center rounded-xl text-[#FADFB6] transition-colors hover:bg-[#FADFB6]/10 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#FADFB6]"
          >
            <ChevronLeft className="h-6 w-6" />
          </button>
          <h1 className={`${draft ? "text-[27px] font-bold text-white" : selectedProduct ? "text-[23px] font-semibold text-[#FADFB6]" : "text-[27px] font-semibold text-[#FADFB6]"} tracking-tight`}>
            {draft ? "Add product" : selectedProduct ? "Product details" : "Dropbuy"}
          </h1>
          {selectedProduct && (
            <button type="button" aria-label="Product actions" aria-haspopup="dialog" aria-expanded={productActionsOpen}
              onClick={() => { triggerTapHaptic(); setProductActionsOpen(true); }}
              className="absolute right-5 flex h-11 w-11 items-center justify-center rounded-xl text-[#FADFB6] transition-colors hover:bg-white/10 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#FADFB6]">
              <MoreVertical className="h-6 w-6 stroke-[2.5]" />
            </button>
          )}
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
          <main className="flex flex-1 flex-col gap-4 px-5 pt-1 pb-8">
            <section className="space-y-1.5 rounded-[15px] border-2 border-[#B8B4A2] bg-[#211F18] p-3">
              <p className="text-[11px] font-extrabold uppercase tracking-[0.17em] text-[#B8B4A2]">Product Added Price</p>
              <p className="min-h-[34px] break-words text-[14px] font-semibold leading-[34px] text-[#E8E2CE]">{(() => { const initialPrice = selectedProduct.addedPrice ?? [...(selectedProduct.priceHistory ?? [])].sort((a, b) => a.timestamp - b.timestamp)[0]?.price; return initialPrice ? `${selectedProduct.currency ? selectedProduct.currency + " " : ""}${initialPrice}` : "Not available"; })()}</p>
            </section>
            <section className="grid grid-cols-2 gap-3">
              <div className="space-y-1.5 rounded-[15px] border-2 border-[#B8B4A2] bg-[#211F18] p-3">
                <p className="text-[11px] font-extrabold uppercase tracking-[0.17em] text-[#B8B4A2]">Current Price</p>
                <p className="min-h-[34px] break-words text-[14px] font-semibold leading-[34px] text-[#E8E2CE]">{selectedProduct.currentPrice ? `${selectedProduct.currency ? selectedProduct.currency + " " : ""}${selectedProduct.currentPrice}` : "Not available"}</p>
              </div>
              <div className="space-y-1.5 rounded-[15px] border-2 border-[#B8B4A2] bg-[#211F18] p-3">
                <p className="text-[11px] font-extrabold uppercase tracking-[0.17em] text-[#B8B4A2]">Target Price</p>
                <p className="min-h-[34px] break-words text-[14px] font-semibold leading-[34px] text-[#E8E2CE]">{selectedProduct.currency ? `${selectedProduct.currency} ` : ""}{selectedProduct.targetPrice}</p>
              </div>
            </section>
            <section className="space-y-1.5">
              <p className="block text-[11px] font-extrabold uppercase tracking-[0.17em] text-[#B8B4A2]">Product Image</p>
              <div className="flex min-h-[190px] items-center justify-center overflow-hidden rounded-[15px] border-2 border-[#B8B4A2] bg-[#211F18]">
                {selectedProduct.imageUrl ? <img src={selectedProduct.imageUrl} alt={selectedProduct.title} className="max-h-[280px] w-full object-contain" /> : <div className="flex flex-col items-center gap-2 py-8 text-[#B8B4A2]"><ShoppingBag className="h-10 w-10" /><span className="text-xs">Image not available</span></div>}
              </div>
            </section>

            <section className="space-y-2.5">
              <div className="w-fit rounded-[12px] border-2 border-[#B8B4A2] bg-[#211F18] px-4 py-2 text-[13px] font-extrabold uppercase tracking-[0.17em] text-[#E8E2CE]">Price History</div>
              <div className="-mx-5 overflow-x-auto overflow-y-hidden rounded-none border-y-2 border-[#B8B4A2] bg-[#211F18] p-3">
                {(() => {
                  const history = [...(selectedProduct.priceHistory ?? [])]
                    .filter((point) => Number.isFinite(Number(point.price)) && Number(point.price) >= 0 && Number.isFinite(point.timestamp) && point.timestamp > 0)
                    .sort((a, b) => a.timestamp - b.timestamp);
                  if (history.length === 0) {
                    return <div className="flex min-h-[230px] items-center justify-center px-5 text-center text-[12px] leading-relaxed text-[#B8B4A2]">Your graph will begin when the first successful price check is recorded.</div>;
                  }
                  const addedPoint = history[0];
                  const addedPrice = Number(addedPoint.price);
                  // Display at most the latest 10 successful price-history points.
                  // history is sorted oldest-to-newest above, so index 0 is the leftmost
                  // (oldest visible) time and the final index is the rightmost (newest).
                  // Once an 11th point arrives, slice drops the oldest point from the left.
                  // Keep the complete history stored for the Recorded Checks total.
                  const visibleHistory = history.slice(Math.max(0, history.length - 10));
                  const targetPrice = Number(selectedProduct.targetPrice);
                  const validTarget = Number.isFinite(targetPrice) && targetPrice >= 0;
                  // Reference levels are measured from Product Added Price.
                  // Consecutive gaps are 10, 10, 25, 25 on BOTH sides:
                  // +10, +20, +45, +70 and -10, -20, -45, -70.
                  const referenceGaps = [10, 10, 25, 25];
                  const referenceOffsets = [0];
                  let cumulativeOffset = 0;
                  for (const gap of referenceGaps) {
                    cumulativeOffset += gap;
                    referenceOffsets.push(cumulativeOffset, -cumulativeOffset);
                  }
                  // Scale against the currently visible history and target only. Older,
                  // off-screen records must not compress the reference-line spacing.
                  const visibleDeviations = visibleHistory.map((point) => Math.abs(Number(point.price) - addedPrice));
                  if (validTarget) visibleDeviations.push(Math.abs(targetPrice - addedPrice));
                  const maxDeviation = Math.max(cumulativeOffset, ...visibleDeviations);
                  const extraSteps = Math.max(0, Math.ceil((maxDeviation - cumulativeOffset) / 25));
                  for (let step = 1; step <= extraSteps; step += 1) {
                    const extendedOffset = cumulativeOffset + step * 25;
                    referenceOffsets.push(extendedOffset, -extendedOffset);
                  }
                  // Make the target price a real reference level, not a floating line
                  // between two levels. This keeps its line aligned with the chart's
                  // evenly spaced horizontal reference lines.
                  const targetOffset = validTarget ? targetPrice - addedPrice : null;
                  if (targetOffset !== null && !referenceOffsets.some((offset) => Math.abs(offset - targetOffset) < 0.000001)) {
                    referenceOffsets.push(targetOffset);
                  }
                  const tickOffsets = referenceOffsets.sort((a, b) => b - a);
                  const chartWidth = Math.max(360, (visibleHistory.length - 1) * 70 + 116);
                  const left = 58, right = chartWidth - 18, top = 28, center = 124, bottom = 220;
                  // Give every adjacent reference line the same vertical distance.
                  // Price values remain attached to their correct reference levels,
                  // while the vertical price scale is piecewise-linear between them.
                  const referenceStep = (bottom - top) / Math.max(1, tickOffsets.length - 1);
                  // Anchor the time axis to the product-added time, then advance by
                  // the selected check interval. Show at most the latest 10 slots:
                  // new slots appear on the right and the oldest slot drops off the left.
                  const intervalMs = Number(selectedProduct.checkIntervalMinutes) > 0
                    ? Number(selectedProduct.checkIntervalMinutes) * 60 * 1000
                    : 0;
                  const firstVisibleSlot = Math.max(0, history.length - visibleHistory.length);
                  const scheduledTimes = visibleHistory.map((point, index) =>
                    intervalMs > 0
                      ? selectedProduct.createdAt + (firstVisibleSlot + index) * intervalMs
                      : point.timestamp
                  );
                  const firstTime = scheduledTimes[0];
                  const lastTime = scheduledTimes[scheduledTimes.length - 1];
                  const xFor = (index: number) => visibleHistory.length === 1 ? (left + right) / 2 : left + (index / (visibleHistory.length - 1)) * (right - left);
                  const yFor = (value: number) => {
                    const offset = value - addedPrice;
                    for (let index = 0; index < tickOffsets.length - 1; index += 1) {
                      const upper = tickOffsets[index];
                      const lower = tickOffsets[index + 1];
                      if (offset <= upper && offset >= lower) {
                        const fraction = upper === lower ? 0 : (upper - offset) / (upper - lower);
                        return top + (index + fraction) * referenceStep;
                      }
                    }
                    return offset > tickOffsets[0] ? top : bottom;
                  };
                  const coordinates = visibleHistory.map((point, index) => ({ x: xFor(index), y: yFor(Number(point.price)), point }));
                  const line = coordinates.map((point) => point.x + "," + point.y).join(" ");
                  const currency = selectedProduct.currency || addedPoint.currency || "₹";
                  const timeLabels = scheduledTimes.map((timestamp, index) => ({ x: xFor(index), label: formatHistoryTime(timestamp, lastTime - firstTime >= 24 * 60 * 60 * 1000) }));
                  return (
                    <div className="space-y-3">
                      <svg width={chartWidth} viewBox={"0 0 " + chartWidth + " 270"} role="img" aria-label={"Price history chart centred on added price " + addedPrice + ", with stepped price levels and target price " + selectedProduct.targetPrice + "."} className="block h-auto max-w-none overflow-visible">
                        {tickOffsets.map((offset) => {
                          const value = addedPrice + offset;
                          const y = yFor(value);
                          const isTargetLevel = targetOffset !== null && Math.abs(offset - targetOffset) < 0.000001;
                          const isAddedLevel = offset === 0;
                          const currencyLabel = ({ "₹": "INR", "$": "USD", "€": "EUR", "£": "GBP", "¥": "JPY", INR: "INR", USD: "USD", EUR: "EUR", GBP: "GBP", JPY: "JPY" } as Record<string, string>)[currency] || currency;
                          return <g key={offset}>
                            <line x1={left} y1={y} x2={right} y2={y} stroke={isTargetLevel ? "#35C65F" : "#B8B4A2"} strokeWidth={isTargetLevel ? "1.6" : isAddedLevel ? "1.8" : "1"} strokeDasharray={isAddedLevel ? "5 4" : "3 4"} />
                            <text x="0" y={y + 3} fill={isTargetLevel ? "#35C65F" : isAddedLevel ? "#E8E2CE" : "#B8B4A2"} fontSize="9" fontWeight={isTargetLevel || isAddedLevel ? "700" : "400"}>{isTargetLevel ? currencyLabel : currency} {formatHistoryPrice(String(Math.max(0, value)))}</text>
                          </g>;
                        })}
                        {history.length > 1 && <polyline points={line} fill="none" stroke="#B8B4A2" strokeWidth="2.8" strokeLinecap="round" strokeLinejoin="round" />}
                        {coordinates.map((point, index) => <g key={String(point.point.timestamp) + "-" + index}><circle cx={point.x} cy={point.y} r={index === 0 ? 5 : 3.8} fill="#B8B4A2" /><title>{currency} {point.point.price} · {new Date(point.point.timestamp).toLocaleString()}</title></g>)}
                        {visibleHistory[0].timestamp === history[0].timestamp && <rect x={Math.max(left, Math.min(right - 84, coordinates[0].x - 38))} y={Math.max(top - 19, center - 25)} width="76" height="17" rx="6" fill="#3A3528" />}
                        {visibleHistory[0].timestamp === history[0].timestamp && <text x={Math.max(left + 38, Math.min(right - 46, coordinates[0].x))} y={center - 13} textAnchor="middle" fill="#E8E2CE" fontSize="9" fontWeight="700">ADDED · {currency}{formatHistoryPrice(String(addedPrice))}</text>}
                        <line x1={left} y1={bottom + 10} x2={right} y2={bottom + 10} stroke="#625B4D" strokeWidth="1" />
                        {timeLabels.map((item, index) => <text key={index} x={item.x} y="251" textAnchor={index === 0 ? "start" : index === timeLabels.length - 1 ? "end" : "middle"} fill="#B8B4A2" fontSize="9">{item.label}</text>)}
                      </svg>
                    </div>
                  );
                })()}
              </div>
            </section>
            <div className="grid grid-cols-2 gap-3">
              <section className="min-w-0 space-y-2.5 rounded-[15px] border-2 border-[#B8B4A2] bg-[#211F18] p-3">
                <p className="text-[11px] font-extrabold uppercase tracking-[0.17em] text-[#B8B4A2]">Checks</p>
                <p className="min-h-[34px] text-[14px] font-semibold leading-[34px] text-[#E8E2CE]">{selectedProduct.totalChecks ?? Math.max(0, (selectedProduct.priceHistory ?? []).length - 1)} checks</p>
              </section>
              <section className="min-w-0 space-y-2.5 rounded-[15px] border-2 border-[#B8B4A2] bg-[#211F18] p-3">
                <p className="text-[11px] font-extrabold uppercase tracking-[0.17em] text-[#B8B4A2]">Price Check in every</p>
                <p className="min-h-[34px] text-[14px] font-semibold leading-[34px] text-[#E8E2CE]">{formatCheckInterval(selectedProduct.checkIntervalMinutes)}</p>
              </section>
            </div>
            <section className="space-y-3 rounded-[15px] border-2 border-[#B8B4A2] bg-[#211F18] p-3 text-[#E8E2CE]">
              <div className="space-y-1.5">
                <p className="text-[11px] font-extrabold uppercase tracking-[0.17em] text-[#B8B4A2]">Product Name</p>
                <p className="break-words text-[14px] font-semibold">{selectedProduct.title}</p>
              </div>
              <div className="space-y-1.5">
                <p className="text-[11px] font-extrabold uppercase tracking-[0.17em] text-[#B8B4A2]">Product Link</p>
                <a href={selectedProduct.url} target="_blank" rel="noopener noreferrer" className="block break-all text-[12px] font-medium text-[#E8E2CE] underline underline-offset-2">{selectedProduct.url}</a>
              </div>
            </section>
            <section className="grid grid-cols-2 gap-3 rounded-[24px] border-2 border-[#B8B4A2] bg-[#211F18] px-4 py-5 text-[#E8E2CE]">
              <div className="min-w-0 space-y-2">
                <p className="text-[11px] font-extrabold uppercase tracking-[0.17em] text-[#B8B4A2]">Added</p>
                <p className="whitespace-nowrap text-[11px] font-bold leading-snug tracking-tight">{new Date(selectedProduct.createdAt).toLocaleString("en-US", { month: "short", day: "numeric", year: "numeric", hour: "numeric", minute: "2-digit", hour12: true })}</p>
              </div>
              <div className="min-w-0 space-y-2 text-right">
                <p className="text-[11px] font-extrabold uppercase tracking-[0.17em] text-[#B8B4A2]">Last Update</p>
                <p className="whitespace-nowrap text-[11px] font-bold leading-snug tracking-tight">{selectedProduct.lastCheckedAt ? new Date(selectedProduct.lastCheckedAt).toLocaleString("en-US", { month: "short", day: "numeric", year: "numeric", hour: "numeric", minute: "2-digit", hour12: true }) : "Not updated yet"}</p>
              </div>
            </section>
          </main>
         ) : draft ? (
          <main className="flex flex-1 flex-col gap-4 px-5 pt-1 pb-8">
            <section className="space-y-3">
              <div className="space-y-1.5"><label htmlFor="dropbuy-product-name" className="block text-[11px] font-extrabold uppercase tracking-[0.17em] text-[#B8B4A2]">Product Name</label><input id="dropbuy-product-name" type="text" value={draft.title} onChange={(event) => setDraft((current) => current ? { ...current, title: event.target.value } : current)} placeholder="Product name" className="h-[51px] w-full rounded-[15px] border-2 border-[#B8B4A2] bg-[#211F18] px-4 text-[13px] font-semibold text-[#E8E2CE] placeholder:text-[#8E8879] outline-none focus:border-[#E8E2CE]" /></div>
              <div className="space-y-1.5"><label htmlFor="dropbuy-product-link" className="block text-[11px] font-extrabold uppercase tracking-[0.17em] text-[#B8B4A2]">Product Link</label><input id="dropbuy-product-link" type="url" inputMode="url" value={draft.url} onChange={(event) => setDraft((current) => current ? { ...current, url: event.target.value } : current)} placeholder="Product website link" className="h-[51px] w-full rounded-[15px] border-2 border-[#B8B4A2] bg-[#211F18] px-4 text-[13px] font-semibold text-[#E8E2CE] placeholder:text-[#8E8879] outline-none focus:border-[#E8E2CE]" /></div>
            </section>
            <section className="flex justify-center">
              <div className="flex h-[140px] w-[140px] shrink-0 items-center justify-center overflow-hidden rounded-[17px] border-2 border-[#B8B4A2] bg-[#211F18]">{activeDraftImage && !imageFailed ? <img src={activeDraftImage} alt={draft.title} onError={() => { if (draft.imageUrls && imageIndex + 1 < draft.imageUrls.length) setImageIndex((index) => index + 1); else setImageFailed(true); }} className="h-full w-full object-contain" /> : <ShoppingBag className="h-9 w-9 text-[#B8B4A2]" />}</div>
            </section>
            <section className="space-y-3">
              <div className="space-y-1.5"><label htmlFor="dropbuy-current-price" className="block text-[11px] font-extrabold uppercase tracking-[0.17em] text-[#B8B4A2]">Current Price</label><div className="flex h-[51px] w-full items-center rounded-[15px] border-2 border-[#B8B4A2] bg-[#211F18] px-4 focus-within:border-[#E8E2CE]"><span className="mr-2 shrink-0 text-[14px] font-semibold text-[#E8E2CE]">{currencySymbol}</span><span id="dropbuy-current-price" aria-label="Automatically detected current price" className="h-full min-w-0 flex-1 overflow-hidden text-ellipsis whitespace-nowrap bg-transparent text-[13px] font-semibold leading-[49px] text-[#E8E2CE]">{editCurrentPrice || "Waiting for detected price"}</span></div></div>
              <div className="space-y-1.5"><label htmlFor="dropbuy-target-price" className="block text-[11px] font-extrabold uppercase tracking-[0.17em] text-[#B8B4A2]">Target Price</label><div className="flex h-[51px] w-full items-center rounded-[15px] border-2 border-[#B8B4A2] bg-[#211F18] px-4 focus-within:border-[#E8E2CE]"><span className="mr-2 shrink-0 text-[14px] font-semibold text-[#E8E2CE]">{currencySymbol}</span><input id="dropbuy-target-price" type="number" inputMode="decimal" min="0.01" step="0.01" value={targetPrice} onChange={(event) => setTargetPrice(event.target.value)} placeholder="Enter amount" className="h-full min-w-0 flex-1 bg-transparent text-[14px] font-semibold text-[#E8E2CE] placeholder:text-[#8E8879] outline-none" /></div></div>
            </section>
            <section className="space-y-3">
              <div className="w-fit rounded-md border-2 border-[#B8B4A2] bg-[#211F18]/80 px-3 py-1 text-[11px] font-extrabold uppercase tracking-[0.16em] text-[#E8E2CE]">Price Check in Every</div>
              <div className="grid grid-cols-4 gap-2">
                {[["5","5 min"],["10","10 min"],["20","20 min"],["25","25 min"],["30","30 min"],["45","45 min"],["60","1h"],["90","1h 30 min"],["120","2h"]].map(([value,label]) => <button key={value} type="button" aria-pressed={checkIntervalMinutes === value} onClick={() => setCheckIntervalMinutes(value)} className={`min-h-[43px] rounded-[12px] border-2 border-[#B8B4A2] text-[13px] font-extrabold ${checkIntervalMinutes === value ? "bg-[#F1EEDC] text-[#292619]" : "bg-[#211F18] text-[#B8B4A2]"}`}>{label}</button>)}
              </div>
            </section>
            {metadataNotice && <p role="status" className="rounded-xl border border-[#B8B4A2] bg-[#211F18] px-3 py-2 text-[12px] leading-relaxed text-[#E8E2CE]">{metadataNotice}</p>}
            <div
              ref={addSlideTrackRef}
              aria-label="Swipe to Add Product"
              className="relative mt-1 flex h-[58px] w-full select-none items-center justify-center overflow-hidden rounded-[28px] bg-[#F97316] shadow-sm"
            >
              <span
                className="pointer-events-none text-[15px] font-semibold text-white transition-opacity duration-150"
                style={{ opacity: addSlideStatus === "idle" ? Math.max(0.2, 1 - addSlideProgress * 1.35) : 1 }}
              >
                {addSlideStatus === "idle" ? "Add Product" : addSlideStatus === "waiting" ? "Adding..." : "Product added"}
              </span>
              <div
                role="slider"
                aria-valuemin={0}
                aria-valuemax={100}
                aria-valuenow={addSlideStatus === "idle" ? Math.round(addSlideProgress * 100) : 100}
                aria-label="Swipe right to add product"
                tabIndex={0}
                onPointerDown={handleAddSlidePointerDown}
                onPointerMove={handleAddSlidePointerMove}
                onPointerUp={handleAddSlidePointerEnd}
                onPointerCancel={handleAddSlidePointerCancel}
                onKeyDown={(event) => {
                  if ((event.key === "Enter" || event.key === " ") && addSlideStatus === "idle") {
                    event.preventDefault();
                    completeAddSlide();
                  }
                }}
                style={{ transform: addSlideStatus === "idle" ? `translateX(${addSlideX}px)` : undefined }}
                className={`absolute top-[5px] flex h-[48px] w-[48px] touch-none items-center justify-center rounded-full bg-white text-[#F97316] shadow-md ${addSlideStatus === "idle" ? "left-[5px] cursor-grab active:cursor-grabbing" : "right-[5px]"} ${!addSlideDragging && addSlideStatus === "idle" ? "transition-transform duration-200 ease-out" : ""}`}
              >
                {addSlideStatus === "idle" ? <ArrowRight className="h-5 w-5 stroke-[2.5]" /> : <Check className="h-5 w-5 stroke-[2.75]" />}
              </div>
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
                  className="w-full rounded-[22px] border-2 border-[#D7B68E] bg-[#111111] px-5 py-6 text-center shadow-[0_8px_24px_rgba(0,0,0,0.22)]"
                >
                  <p className="text-[16px] leading-relaxed text-[#E4E4E4]">
                    Add a product link and set your target price. When the product price drops to your target price, Dropbuy reminds you to buy the product.
                  </p>
                </section>
              </div>
            ) : (
              <div className="space-y-3">
                {products.map((product) => (
                  <article key={product.id} role="button" tabIndex={0} onClick={() => setSelectedProduct(product)} onKeyDown={(event) => { if (event.key === "Enter" || event.key === " ") { event.preventDefault(); setSelectedProduct(product); } }} className="cursor-pointer rounded-[15px] border-2 border-[#B8B4A2] bg-[#211F18] p-4">
                    <div className="flex items-center gap-3">
                      <div className="flex h-[84px] w-[84px] shrink-0 items-center justify-center overflow-hidden rounded-xl border-2 border-[#B8B4A2] bg-[#211F18]">
                        {product.imageUrl ? (
                          <img src={product.imageUrl} alt={product.title} className="h-full w-full object-contain" />
                        ) : (
                          <ShoppingBag className="h-8 w-8 text-[#B8B4A2]" />
                        )}
                      </div>
                      <div className="min-w-0 flex-1">
                        <h2 className="truncate text-[14px] font-semibold text-[#E8E2CE]">{product.title}</h2>
                        <p className="mt-1 truncate text-[11px] text-[#B8B4A2]">Store: {product.storeName || getStoreName(product.url)}</p>
                        <p className="mt-2 truncate text-[12px] font-bold text-[#E8E2CE]">
                          Target: {product.currency === "INR" ? "₹" : product.currency || ""}{product.currency ? " " : ""}{product.targetPrice}
                        </p>
                      </div>
                    </div>
                    <div className="mt-2 flex justify-end text-[10px] font-medium text-[#B8B4A2]">
                      {new Date(product.createdAt).toLocaleString("en-IN", { day: "2-digit", month: "short", year: "numeric", hour: "2-digit", minute: "2-digit", hour12: true })}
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
                className="flex h-9 w-9 items-center justify-center bg-transparent text-[23px] leading-none text-white"
              >
                ×
              </button>
            </header>
            <div className="mx-auto w-full max-w-md">
              <h3 className="mb-5 text-[22px] font-bold text-[#F4EBD0]">Add the product link from any shop</h3>
              <input
                autoFocus
                type="text"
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

        {productActionsOpen && selectedProduct && (
          <div className="fixed inset-0 z-[100] flex items-center justify-center bg-black/75 px-5 py-8 backdrop-blur-[3px]" role="presentation" onClick={() => setProductActionsOpen(false)}>
            <div role="dialog" aria-modal="true" aria-label="Product actions" className="w-full max-w-[420px] rounded-[28px] border border-[#6D6758] bg-[linear-gradient(145deg,#242116_0%,#100F0B_58%,#1D1A12_100%)] p-3 shadow-[0_22px_70px_rgba(0,0,0,0.65)]" onClick={(event) => event.stopPropagation()}>
              <div className="mx-auto mb-4 mt-1 h-1.5 w-14 rounded-full bg-[#716B5D]" />
              <div className="space-y-2.5">
                <button type="button" onClick={handleOpenProductLink} className="flex min-h-[88px] w-full items-center gap-4 rounded-[19px] border-2 border-[#B8B4A2] bg-[#15130D]/90 px-3 text-left text-[#E8E2CE] transition-colors hover:bg-[#29251A] focus-visible:outline-2 focus-visible:outline-[#E8E2CE]">
                  <span className="flex h-[64px] w-[64px] shrink-0 items-center justify-center rounded-[18px] border-2 border-[#B8B4A2] bg-[#211F18]"><ExternalLink className="h-7 w-7" strokeWidth={2.2} /></span>
                  <span className="flex-1 text-[16px] font-bold">Open Link</span><ChevronRight className="mr-1 h-5 w-5 text-[#B8B4A2]" />
                </button>
                <button type="button" onClick={handleShareProduct} className="flex min-h-[88px] w-full items-center gap-4 rounded-[19px] border-2 border-[#B8B4A2] bg-[#15130D]/90 px-3 text-left text-[#E8E2CE] transition-colors hover:bg-[#29251A] focus-visible:outline-2 focus-visible:outline-[#E8E2CE]">
                  <span className="flex h-[64px] w-[64px] shrink-0 items-center justify-center rounded-[18px] border-2 border-[#B8B4A2] bg-[#211F18]"><Share2 className="h-7 w-7" strokeWidth={2.2} /></span>
                  <span className="flex-1 text-[16px] font-bold">Share</span><ChevronRight className="mr-1 h-5 w-5 text-[#B8B4A2]" />
                </button>
                <button type="button" onClick={handleDeleteProduct} className="flex min-h-[88px] w-full items-center gap-4 rounded-[19px] border-2 border-[#F07870] bg-[#15110F]/95 px-3 text-left text-[#F07870] transition-colors hover:bg-[#3A1917] focus-visible:outline-2 focus-visible:outline-[#F07870]">
                  <span className="flex h-[64px] w-[64px] shrink-0 items-center justify-center rounded-[18px] border-2 border-[#F07870] bg-[#D83D36] text-white shadow-[inset_0_1px_3px_rgba(255,255,255,0.3)]"><Trash2 className="h-7 w-7" fill="currentColor" strokeWidth={1.8} /></span>
                  <span className="flex-1 text-[16px] font-bold">Delete</span><ChevronRight className="mr-1 h-5 w-5 text-[#F07870]" />
                </button>
              </div>
            </div>
          </div>
        )}
    </div>
  );
}
