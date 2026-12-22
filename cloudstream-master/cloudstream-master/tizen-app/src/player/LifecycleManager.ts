import { PlayerState } from "./PlayerAdapter";
import { PlayerStateManager } from "./PlayerStateManager";

export interface AppCommonApi {
  AppCommonScreenSaverState?: {
    SCREEN_SAVER_OFF?: number;
    SCREEN_SAVER_ON?: number;
  };
  setScreenSaver?: (
    state: number,
    successCallback?: () => void,
    errorCallback?: (err: unknown) => void
  ) => void;
}

export interface LifecycleManagerOptions {
  stateManager: PlayerStateManager;
  suspend: () => Promise<void>;
  restore: () => Promise<void>;
  onResumeReady?: () => Promise<void>;
  doc?: Pick<Document, "hidden" | "visibilityState" | "addEventListener" | "removeEventListener">;
  getAppCommon?: () => AppCommonApi | undefined;
}

export class LifecycleManager {
  private readonly stateManager: PlayerStateManager;
  private readonly onSuspend: () => Promise<void>;
  private readonly onRestore: () => Promise<void>;
  private readonly onResumeReady?: () => Promise<void>;
  private readonly doc?: Pick<Document, "hidden" | "visibilityState" | "addEventListener" | "removeEventListener">;
  private readonly getAppCommon: () => AppCommonApi | undefined;
  private readonly boundVisibilityHandler: () => void;
  private unsubscribeState?: () => void;
  private screenSaverEnabled = true;
  private pendingSuspend = false;

  constructor(options: LifecycleManagerOptions) {
    this.stateManager = options.stateManager;
    this.onSuspend = options.suspend;
    this.onRestore = options.restore;
    this.onResumeReady = options.onResumeReady;
    this.doc = options.doc !== undefined ? options.doc : (typeof document !== "undefined" ? document : undefined);
    this.getAppCommon =
      options.getAppCommon ||
      (() => {
        if (typeof window !== "undefined") {
          const w = window as unknown as { webapis?: { appcommon?: AppCommonApi } };
          return w.webapis && w.webapis.appcommon ? w.webapis.appcommon : undefined;
        }
        return undefined;
      });

    this.boundVisibilityHandler = () => {
      this.handleVisibilityChange();
    };

    if (this.doc && typeof this.doc.addEventListener === "function") {
      this.doc.addEventListener("visibilitychange", this.boundVisibilityHandler);
    }

    this.unsubscribeState = this.stateManager.onStateChange((nextState: PlayerState) => {
      if (nextState === "PLAYING") {
        this.setScreenSaver(false);
      } else {
        if (nextState === "NONE") {
          this.pendingSuspend = false;
        }
        this.setScreenSaver(true);
      }
    });
  }

  public isScreenSaverEnabled(): boolean {
    return this.screenSaverEnabled;
  }

  public isHidden(): boolean {
    return this.doc
      ? Boolean(this.doc.hidden || this.doc.visibilityState === "hidden")
      : false;
  }

  public hasPendingSuspend(): boolean {
    return this.pendingSuspend;
  }

  public clearPendingSuspend(): void {
    this.pendingSuspend = false;
  }

  public setScreenSaver(enable: boolean): void {
    this.screenSaverEnabled = enable;
    try {
      const appCommon = this.getAppCommon();
      if (!appCommon || typeof appCommon.setScreenSaver !== "function") {
        return;
      }
      const states = appCommon.AppCommonScreenSaverState || {};
      const offVal = typeof states.SCREEN_SAVER_OFF === "number" ? states.SCREEN_SAVER_OFF : 0;
      const onVal = typeof states.SCREEN_SAVER_ON === "number" ? states.SCREEN_SAVER_ON : 1;
      appCommon.setScreenSaver(enable ? onVal : offVal);
    } catch (e) {
      // Safe no-op on desktop browsers or restricted environments
    }
  }

  public handleVisibilityChange(): Promise<void> {
    const hidden = this.isHidden();
    const currentState = this.stateManager.getState();

    if (hidden) {
      this.setScreenSaver(true);
      if (currentState === "PLAYING" || currentState === "PAUSED") {
        this.pendingSuspend = false;
        return this.onSuspend().catch(() => undefined);
      }
      if (currentState === "IDLE" || currentState === "PREPARING" || currentState === "READY") {
        this.pendingSuspend = true;
      }
      return Promise.resolve();
    }

    const wasPending = this.pendingSuspend;
    this.pendingSuspend = false;

    if (currentState === "SUSPENDED_PLAYING" || currentState === "SUSPENDED_PAUSED") {
      return this.onRestore().catch(() => undefined);
    }
    if (wasPending && currentState === "READY" && this.onResumeReady) {
      return this.onResumeReady().catch(() => undefined);
    }
    return Promise.resolve();
  }

  public dispose(): void {
    if (this.doc && typeof this.doc.removeEventListener === "function") {
      this.doc.removeEventListener("visibilitychange", this.boundVisibilityHandler);
    }
    if (this.unsubscribeState) {
      this.unsubscribeState();
      this.unsubscribeState = undefined;
    }
    this.pendingSuspend = false;
    this.setScreenSaver(true);
  }
}
