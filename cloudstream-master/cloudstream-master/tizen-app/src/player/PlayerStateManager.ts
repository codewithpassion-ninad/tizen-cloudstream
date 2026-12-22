import { PlayerState } from "./PlayerAdapter";

const VALID_TRANSITIONS: Record<PlayerState, PlayerState[]> = {
  NONE: ["IDLE"],
  IDLE: ["PREPARING", "NONE"],
  PREPARING: ["READY", "NONE"],
  READY: ["PLAYING", "NONE"],
  PLAYING: ["PAUSED", "SUSPENDED_PLAYING", "NONE"],
  PAUSED: ["PLAYING", "SUSPENDED_PAUSED", "NONE"],
  SUSPENDED_PLAYING: ["PLAYING", "NONE"],
  SUSPENDED_PAUSED: ["PAUSED", "NONE"]
};

export type StateListener = (state: PlayerState, prevState: PlayerState) => void;

export class PlayerStateManager {
  private state: PlayerState = "NONE";
  private listeners: StateListener[] = [];
  private queueTail: Promise<void> = Promise.resolve();

  public getState(): PlayerState {
    return this.state;
  }

  public canTransition(from: PlayerState, to: PlayerState): boolean {
    const allowed = VALID_TRANSITIONS[from];
    return allowed ? allowed.indexOf(to) !== -1 : false;
  }

  public transition(nextState: PlayerState): PlayerState {
    if (this.state === nextState) {
      return this.state;
    }
    if (!this.canTransition(this.state, nextState)) {
      throw new Error("Invalid player state transition: " + this.state + " -> " + nextState);
    }
    const prev = this.state;
    this.state = nextState;
    for (let i = 0; i < this.listeners.length; i++) {
      try {
        this.listeners[i](nextState, prev);
      } catch (e) {
        // Isolate listener exceptions
      }
    }
    return this.state;
  }

  public reset(): void {
    const prev = this.state;
    this.state = "NONE";
    if (prev !== "NONE") {
      for (let i = 0; i < this.listeners.length; i++) {
        try {
          this.listeners[i]("NONE", prev);
        } catch (e) {
          // Isolate listener exceptions
        }
      }
    }
  }

  public onStateChange(listener: StateListener): () => void {
    this.listeners.push(listener);
    return () => {
      this.listeners = this.listeners.filter((l) => l !== listener);
    };
  }

  /**
   * Serializes all adapter commands through an internal FIFO promise queue
   * so concurrent user/lifecycle calls never interleave or violate AVPlay state rules.
   */
  public enqueue<T>(command: () => Promise<T> | T): Promise<T> {
    const run = this.queueTail.then(() => Promise.resolve().then(command));
    this.queueTail = run.then(
      () => undefined,
      () => undefined
    );
    return run;
  }
}
