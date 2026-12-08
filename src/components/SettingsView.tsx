import { useRef, useState } from "react";
import type { ChangeEvent } from "react";
import {
  Camera,
  ChevronRight,
  CircleHelp,
  LockKeyhole,
  Mic,
  Pencil,
  ShieldCheck,
  MessageSquarePlus,
  X,
} from "lucide-react";
import type { UserAccount } from "../types/reminder";
import { ProfileImageStore } from "../services/storage";

interface SettingsViewProps {
  userAccount: UserAccount;
  onSaveProfile: (profile: { firstName: string; email: string }) => void;
  onToast: (message: string) => void;
  onOpenVoice: () => void;
  onOpenFaq: () => void;
  onOpenPermissions: () => void;
  onOpenFeedback: () => void;
  onOpenPrivacy: () => void;
}

function ProfileIllustration() {
  return <img src="/profile-default.svg" alt="Default profile avatar" className="h-full w-full object-cover" />;
}

function resizeProfileImage(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onerror = () => reject(new Error("Unable to read the selected photo."));
    reader.onload = () => {
      const image = new Image();
      image.onerror = () => reject(new Error("The selected photo could not be opened."));
      image.onload = () => {
        const size = 512;
        const canvas = document.createElement("canvas");
        canvas.width = size;
        canvas.height = size;
        const context = canvas.getContext("2d");
        if (!context) {
          reject(new Error("Photo editing is unavailable on this device."));
          return;
        }
        const cropSize = Math.min(image.naturalWidth, image.naturalHeight);
        const sourceX = (image.naturalWidth - cropSize) / 2;
        const sourceY = (image.naturalHeight - cropSize) / 2;
        context.drawImage(image, sourceX, sourceY, cropSize, cropSize, 0, 0, size, size);
        resolve(canvas.toDataURL("image/jpeg", 0.82));
      };
      image.src = String(reader.result);
    };
    reader.readAsDataURL(file);
  });
}

export function SettingsView({ userAccount, onSaveProfile, onToast, onOpenVoice, onOpenFaq, onOpenPermissions, onOpenFeedback, onOpenPrivacy }: SettingsViewProps) {
  const displayName = userAccount.firstName.trim() || "Remindo user";
  const [profileImage, setProfileImage] = useState<string | null>(() => ProfileImageStore.get());
  const [isEditorOpen, setIsEditorOpen] = useState(false);
  const [name, setName] = useState(userAccount.firstName);
  const [email, setEmail] = useState(userAccount.email);
  const [isSaving, setIsSaving] = useState(false);
  const fileInputRef = useRef<HTMLInputElement>(null);

  const rows = [
    { label: "Voice", Icon: Mic },
    { label: "FAQ", Icon: CircleHelp },
    { label: "Permissions", Icon: ShieldCheck },
    { label: "Feature Request & Issue", Icon: MessageSquarePlus },
    { label: "Privacy Policy", Icon: LockKeyhole },
  ];

  const openEditor = () => {
    setName(userAccount.firstName);
    setEmail(userAccount.email);
    setIsEditorOpen(true);
  };

  const handlePhotoSelected = async (event: ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0];
    event.target.value = "";
    if (!file) return;
    if (!file.type.startsWith("image/")) {
      onToast("Please choose an image file.");
      return;
    }
    try {
      const resized = await resizeProfileImage(file);
      ProfileImageStore.save(resized);
      setProfileImage(resized);
      onToast("Profile photo updated.");
    } catch (error) {
      onToast(error instanceof Error ? error.message : "Unable to update profile photo.");
    }
  };

  const handleSave = () => {
    const trimmedName = name.trim();
    const trimmedEmail = email.trim();
    if (!trimmedName) {
      onToast("Please enter your name.");
      return;
    }
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(trimmedEmail)) {
      onToast("Please enter a valid email address.");
      return;
    }
    setIsSaving(true);
    try {
      onSaveProfile({ firstName: trimmedName, email: trimmedEmail });
      setIsEditorOpen(false);
      onToast("Profile updated successfully.");
    } catch (error) {
      onToast(error instanceof Error ? error.message : "Unable to save your profile.");
    } finally {
      setIsSaving(false);
    }
  };

  return (
    <main className="min-h-screen w-full bg-black px-4 pb-10 pt-[env(safe-area-inset-top)] text-white">
      <h1 className="text-center text-[27px] font-semibold tracking-tight">Settings</h1>

      <section className="mt-[88px] flex flex-col items-center text-center" aria-label="User profile">
        <div className="h-[132px] w-[132px] overflow-hidden rounded-full bg-[#12B8D6] shadow-[0_8px_28px_rgba(0,0,0,0.25)]">
          {profileImage ? (
            <img src={profileImage} alt="Your profile" className="h-full w-full object-cover" />
          ) : (
            <ProfileIllustration />
          )}
        </div>
        <div className="mt-6 flex max-w-full items-center justify-center gap-2">
          <h2 className="max-w-[calc(100%-42px)] truncate text-[25px] font-semibold tracking-tight">
            {displayName}
          </h2>
          <button
            type="button"
            onClick={openEditor}
            aria-label="Edit profile"
            className="flex h-8 w-8 shrink-0 items-center justify-center rounded-full text-[#D7D7DB] transition-colors hover:bg-[#242426] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-white"
          >
            <Pencil className="h-[17px] w-[17px]" strokeWidth={1.9} />
          </button>
        </div>
        <p className="mt-1 max-w-full truncate text-[17px] text-[#A4A4A8]">
          {userAccount.email}
        </p>
      </section>

      <section
        className="mt-[54px] overflow-hidden rounded-[25px] border border-[#343437] bg-[#1C1C1E]"
        aria-label="Settings options"
      >
        {rows.map(({ label, Icon }, index) => (
          <button
            key={label}
            type="button"
            onClick={label === "Voice" ? onOpenVoice : label === "FAQ" ? onOpenFaq : label === "Permissions" ? onOpenPermissions : label === "Feature Request & Issue" ? onOpenFeedback : onOpenPrivacy}
            className={`flex min-h-[64px] w-full items-center justify-between px-5 text-left transition-colors hover:bg-[#29292C] focus-visible:outline-2 focus-visible:outline-inset focus-visible:outline-white ${index < rows.length - 1 ? "border-b border-[#39393C]" : ""}`}
          >
            <span className="flex items-center gap-3.5">
              <Icon className="h-[23px] w-[23px] shrink-0 text-[#D7D7DB]" strokeWidth={1.8} />
              <span className="text-[17px] font-medium tracking-tight text-[#F4F4F5]">{label}</span>
            </span>
            <ChevronRight className="h-[23px] w-[23px] shrink-0 text-[#D7D7DB]" strokeWidth={1.8} />
          </button>
        ))}
      </section>

      {isEditorOpen && (
        <div
          className="fixed inset-0 z-[100] flex items-center justify-center bg-black/75 px-5 py-8"
          role="presentation"
          onMouseDown={(event) => {
            if (event.target === event.currentTarget) setIsEditorOpen(false);
          }}
        >
          <section
            role="dialog"
            aria-modal="true"
            aria-labelledby="edit-profile-title"
            className="w-full max-w-[420px] rounded-[26px] border border-[#3A3A3D] bg-[#1C1C1E] p-5 text-white shadow-[0_24px_80px_rgba(0,0,0,0.65)]"
          >
            <div className="flex items-center justify-between">
              <h2 id="edit-profile-title" className="text-[21px] font-semibold">Edit Profile</h2>
              <button
                type="button"
                onClick={() => setIsEditorOpen(false)}
                aria-label="Close edit profile"
                className="flex h-9 w-9 items-center justify-center rounded-full text-[#B9B9BE] hover:bg-[#303034]"
              >
                <X className="h-5 w-5" />
              </button>
            </div>

            <div className="mt-5 flex flex-col items-center">
              <div className="relative h-[104px] w-[104px] overflow-hidden rounded-full bg-[#12B8D6]">
                {profileImage ? (
                  <img src={profileImage} alt="Profile preview" className="h-full w-full object-cover" />
                ) : (
                  <ProfileIllustration />
                )}
              </div>
              <input
                ref={fileInputRef}
                type="file"
                accept="image/*"
                className="hidden"
                onChange={handlePhotoSelected}
              />
              <button
                type="button"
                onClick={() => fileInputRef.current?.click()}
                className="mt-3 inline-flex min-h-10 items-center gap-2 rounded-full bg-[#303034] px-4 text-[14px] font-medium text-white hover:bg-[#3A3A3F]"
              >
                <Camera className="h-4 w-4" />
                Edit Photo
              </button>
            </div>

            <div className="mt-5 space-y-4">
              <label className="block text-[14px] font-medium text-[#D8D8DC]">
                Name
                <input
                  value={name}
                  onChange={(event) => setName(event.target.value)}
                  autoComplete="name"
                  maxLength={60}
                  className="mt-2 min-h-12 w-full rounded-[13px] border border-[#414145] bg-[#111113] px-4 text-[16px] text-white outline-none focus:border-[#DCC5A3]"
                  placeholder="Enter your name"
                />
              </label>
              <label className="block text-[14px] font-medium text-[#D8D8DC]">
                Email
                <input
                  type="email"
                  value={email}
                  onChange={(event) => setEmail(event.target.value)}
                  autoComplete="email"
                  maxLength={120}
                  className="mt-2 min-h-12 w-full rounded-[13px] border border-[#414145] bg-[#111113] px-4 text-[16px] text-white outline-none focus:border-[#DCC5A3]"
                  placeholder="Enter your email"
                />
              </label>
            </div>

            <button
              type="button"
              onClick={handleSave}
              disabled={isSaving}
              className="mt-6 min-h-12 w-full rounded-[14px] bg-[#E3CEAE] px-4 text-[16px] font-semibold text-[#362013] transition-opacity hover:opacity-90 disabled:opacity-60"
            >
              {isSaving ? "Saving..." : "Save Changes"}
            </button>
          </section>
        </div>
      )}
    </main>
  );
}
