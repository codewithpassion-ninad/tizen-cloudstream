export type NavDirection = "left" | "right" | "up" | "down";

export function registerTizenKeys(): void {
  try {
    if (typeof window !== "undefined") {
      const w = window as unknown as {
        tizen?: {
          tvinputdevice?: {
            registerKeyBatch?: (keys: string[], success?: () => void, err?: (e: unknown) => void) => void;
          };
        };
      };
      if (w.tizen && w.tizen.tvinputdevice && typeof w.tizen.tvinputdevice.registerKeyBatch === "function") {
        w.tizen.tvinputdevice.registerKeyBatch([
          "MediaPlayPause",
          "MediaPlay",
          "MediaPause",
          "MediaStop",
          "MediaFastForward",
          "MediaRewind",
          "ColorF0Red",
          "ColorF1Green",
          "ColorF2Yellow",
          "ColorF3Blue"
        ]);
      }
    }
  } catch (e) {
    // Safe no-op on desktop browsers
  }
}

export function exitTizenApp(): void {
  try {
    if (typeof window !== "undefined") {
      const w = window as unknown as {
        tizen?: {
          application?: {
            getCurrentApplication?: () => { exit: () => void };
          };
        };
      };
      if (w.tizen && w.tizen.application && typeof w.tizen.application.getCurrentApplication === "function") {
        const app = w.tizen.application.getCurrentApplication();
        if (app && typeof app.exit === "function") {
          app.exit();
        }
      }
    }
  } catch (e) {
    // Safe no-op on desktop browsers
  }
}

export function getActiveFocusScope(options: {
  playerOpen: boolean;
  playerDrawerOpen?: boolean;
  sourcePickerOpen?: boolean;
  externalModalOpen?: boolean;
}): Element | Document | null {
  if (typeof document === "undefined") return null;
  if (options.playerOpen) {
    if (options.playerDrawerOpen) {
      const drawer = document.getElementById("player-drawer");
      if (drawer && drawer.className.indexOf("hidden") === -1) return drawer;
    }
    return document.getElementById("player-overlay") || document;
  }
  if (options.sourcePickerOpen) {
    return document.getElementById("source-picker-modal") || document;
  }
  if (options.externalModalOpen) {
    return document.getElementById("external-modal") || document;
  }
  return document.getElementById("app") || document;
}

function hasHiddenClass(el: Element): boolean {
  const cls =
    typeof el.className === "string"
      ? el.className
      : typeof el.getAttribute === "function"
      ? el.getAttribute("class") || ""
      : "";
  return Boolean(cls && /\bhidden\b/.test(cls));
}

function isElementOrAncestorHidden(el: HTMLElement): boolean {
  let cur: Node | null = el;
  while (cur) {
    if (cur.nodeType === 1) {
      if (hasHiddenClass(cur as Element)) {
        return true;
      }
      if (typeof document !== "undefined" && cur === document.body) {
        break;
      }
    }
    cur = cur.parentNode;
  }
  return false;
}

export function getVisibleFocusables(scopeRoot?: Element | Document | null): HTMLElement[] {
  const scope: ParentNode | null = scopeRoot || (typeof document !== "undefined" ? document : null);
  if (!scope) return [];
  const all = scope.querySelectorAll(".focusable");
  const visible: HTMLElement[] = [];
  for (let i = 0; i < all.length; i++) {
    const el = all[i] as HTMLElement & { disabled?: boolean };
    if (el.disabled) continue;
    // Check both offsetParent (real browser) and hidden class on self or ancestors (lightweight DOM test harnesses)
    if (isElementOrAncestorHidden(el)) continue;
    if (el.offsetParent !== null || (typeof window !== "undefined" && (el as unknown as { __testVisible?: boolean }).__testVisible)) {
      visible.push(el);
    }
  }
  return visible;
}

export function focusFirstInScope(scopeRoot?: Element | Document | null): HTMLElement | null {
  const list = getVisibleFocusables(scopeRoot);
  if (list.length === 0) return null;
  list[0].focus();
  return list[0];
}

export function moveSpatialFocus(direction: NavDirection, scopeRoot?: Element | Document | null): HTMLElement | null {
  const list = getVisibleFocusables(scopeRoot);
  if (list.length === 0) return null;

  const current = document.activeElement as HTMLElement | null;
  if (!current || list.indexOf(current) === -1) {
    list[0].focus();
    return list[0];
  }

  const rect = current.getBoundingClientRect();
  const cx = rect.left + rect.width / 2;
  const cy = rect.top + rect.height / 2;

  let best: HTMLElement | null = null;
  let bestScore = Infinity;

  for (let i = 0; i < list.length; i++) {
    const cand = list[i];
    if (cand === current) continue;
    const r = cand.getBoundingClientRect();
    if (r.width === 0 && r.height === 0) continue;
    const x = r.left + r.width / 2;
    const y = r.top + r.height / 2;
    const dx = x - cx;
    const dy = y - cy;

    let valid = false;
    let primary = 0;
    let secondary = 0;

    if (direction === "right" && dx > 5) {
      valid = true;
      primary = dx;
      secondary = Math.abs(dy);
    } else if (direction === "left" && dx < -5) {
      valid = true;
      primary = -dx;
      secondary = Math.abs(dy);
    } else if (direction === "down" && dy > 5) {
      valid = true;
      primary = dy;
      secondary = Math.abs(dx);
    } else if (direction === "up" && dy < -5) {
      valid = true;
      primary = -dy;
      secondary = Math.abs(dx);
    }

    if (valid) {
      const score = primary + secondary * 2.5;
      if (score < bestScore) {
        bestScore = score;
        best = cand;
      }
    }
  }

  if (best) {
    best.focus();
    if (typeof best.scrollIntoView === "function") {
      try {
        best.scrollIntoView({ block: "nearest", inline: "nearest" });
      } catch (e) {
        best.scrollIntoView();
      }
    }
  }
  return best;
}
