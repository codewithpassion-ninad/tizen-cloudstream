export interface RectBox {
  left: number;
  top: number;
  width: number;
  height: number;
}

export class MockTextNode {
  public nodeType = 3;
  public data: string;
  public parentNode: MockElement | null = null;
  public ownerDocument: MockDocument;

  constructor(data: string, doc: MockDocument) {
    this.data = data;
    this.ownerDocument = doc;
  }

  get nextSibling(): MockNode | null {
    if (!this.parentNode) return null;
    const idx = this.parentNode.childNodes.indexOf(this);
    return idx >= 0 && idx + 1 < this.parentNode.childNodes.length
      ? this.parentNode.childNodes[idx + 1]
      : null;
  }

  get textContent(): string {
    return this.data;
  }

  set textContent(v: string) {
    this.data = v == null ? "" : String(v);
  }
}

export type MockNode = MockElement | MockTextNode;

export class MockStyle {
  private props: Record<string, string> = {};

  set cssText(val: string) {
    this.props = {};
    if (!val) return;
    const parts = String(val).split(";");
    for (let i = 0; i < parts.length; i++) {
      const part = parts[i].trim();
      if (!part) continue;
      const colon = part.indexOf(":");
      if (colon > 0) {
        this.props[part.slice(0, colon).trim()] = part.slice(colon + 1).trim();
      }
    }
  }

  get cssText(): string {
    return Object.keys(this.props)
      .map((k) => k + ": " + this.props[k])
      .join("; ");
  }

  setProperty(name: string, value: string): void {
    if (value == null || value === "") {
      delete this.props[name];
    } else {
      this.props[name] = String(value);
    }
  }

  getPropertyValue(name: string): string {
    return this.props[name] || "";
  }
}

function createStyleProxy(): MockStyle & Record<string, unknown> {
  const target = new MockStyle();
  return new Proxy(target, {
    get(t, prop) {
      if (prop in t) {
        const v = (t as unknown as Record<string | symbol, unknown>)[prop];
        return typeof v === "function" ? (v as Function).bind(t) : v;
      }
      if (typeof prop === "string") {
        return t.getPropertyValue(prop);
      }
      return undefined;
    },
    set(t, prop, val) {
      if (prop === "cssText") {
        t.cssText = String(val || "");
        return true;
      }
      if (typeof prop === "string") {
        t.setProperty(prop, val == null ? "" : String(val));
        return true;
      }
      return true;
    }
  }) as MockStyle & Record<string, unknown>;
}

export class MockElement {
  public nodeType = 1;
  public tagName: string;
  public localName: string;
  public namespaceURI: string;
  public ownerDocument: MockDocument;
  public parentNode: MockElement | null = null;
  public childNodes: MockNode[] = [];
  public style: MockStyle & Record<string, unknown>;
  public attributes: Array<{ name: string; value: string }> = [];
  public value = "";
  public checked = false;
  public disabled = false;
  public playsInline = false;
  public src = "";
  public __testVisible = true;
  public __rect: RectBox | null = null;
  public onclick: unknown = null;
  public oninput: unknown = null;
  public onchange: unknown = null;
  public onkeydown: unknown = null;
  public onkeyup: unknown = null;
  public onerror: unknown = null;
  public onmousemove: unknown = null;
  public onmouseenter: unknown = null;
  public onmouseleave: unknown = null;
  public onfocus: unknown = null;
  public onblur: unknown = null;
  public onfocusin: unknown = null;
  public onfocusout: unknown = null;
  private listeners: Record<string, Array<{ fn: Function; capture: boolean }>> = {};

  constructor(tagName: string, doc: MockDocument, namespaceURI = "http://www.w3.org/1999/xhtml") {
    this.localName = tagName.toLowerCase();
    this.tagName = tagName.toUpperCase();
    this.ownerDocument = doc;
    this.namespaceURI = namespaceURI;
    this.style = createStyleProxy();
  }

  get id(): string {
    return this.getAttribute("id") || "";
  }

  set id(v: string) {
    this.setAttribute("id", v);
  }

  get className(): string {
    return this.getAttribute("class") || "";
  }

  set className(v: string) {
    this.setAttribute("class", v);
  }

  get firstChild(): MockNode | null {
    return this.childNodes.length > 0 ? this.childNodes[0] : null;
  }

  get nextSibling(): MockNode | null {
    if (!this.parentNode) return null;
    const idx = this.parentNode.childNodes.indexOf(this);
    return idx >= 0 && idx + 1 < this.parentNode.childNodes.length
      ? this.parentNode.childNodes[idx + 1]
      : null;
  }

  get offsetParent(): MockElement | null {
    let cur: MockElement | null = this;
    while (cur) {
      if (/\bhidden\b/.test(cur.className)) return null;
      cur = cur.parentNode;
    }
    return this.ownerDocument.body;
  }

  get textContent(): string {
    let out = "";
    for (let i = 0; i < this.childNodes.length; i++) {
      out += this.childNodes[i].textContent;
    }
    return out;
  }

  set textContent(v: string | null) {
    this.childNodes = [];
    if (v != null && v !== "") {
      this.appendChild(new MockTextNode(String(v), this.ownerDocument));
    }
  }

  get innerHTML(): string {
    return this.childNodes
      .map((c) => {
        if (c instanceof MockTextNode) return c.data;
        const attrs = c.attributes.map((a) => ` ${a.name}="${a.value}"`).join("");
        return `<${c.localName}${attrs}>${c.innerHTML}</${c.localName}>`;
      })
      .join("");
  }

  set innerHTML(html: string) {
    this.childNodes = [];
    if (html) {
      this.appendChild(new MockTextNode(String(html), this.ownerDocument));
    }
  }

  getAttribute(name: string): string | null {
    const attr = this.attributes.find((a) => a.name === name);
    return attr ? attr.value : null;
  }

  setAttribute(name: string, value: string): void {
    const strVal = String(value);
    if (name === "disabled") {
      this.disabled = strVal !== "false";
    }
    const existing = this.attributes.find((a) => a.name === name);
    if (existing) {
      existing.value = strVal;
    } else {
      this.attributes.push({ name, value: strVal });
    }
  }

  removeAttribute(name: string): void {
    if (name === "disabled") {
      this.disabled = false;
    }
    this.attributes = this.attributes.filter((a) => a.name !== name);
  }

  appendChild<T extends MockNode>(node: T): T {
    return this.insertBefore(node, null);
  }

  insertBefore<T extends MockNode>(node: T, refNode: MockNode | null): T {
    if (node.parentNode) {
      node.parentNode.removeChild(node);
    }
    node.parentNode = this;
    if (refNode) {
      const idx = this.childNodes.indexOf(refNode);
      if (idx >= 0) {
        this.childNodes.splice(idx, 0, node);
        return node;
      }
    }
    this.childNodes.push(node);
    return node;
  }

  removeChild<T extends MockNode>(node: T): T {
    const idx = this.childNodes.indexOf(node);
    if (idx >= 0) {
      this.childNodes.splice(idx, 1);
      node.parentNode = null;
    }
    return node;
  }

  contains(other: MockNode | null): boolean {
    let cur: MockNode | null = other;
    while (cur) {
      if (cur === this) return true;
      cur = cur.parentNode;
    }
    return false;
  }

  addEventListener(type: string, fn: Function, capture = false): void {
    const key = type.toLowerCase();
    if (!this.listeners[key]) this.listeners[key] = [];
    this.listeners[key].push({ fn, capture: Boolean(capture) });
  }

  removeEventListener(type: string, fn: Function, capture = false): void {
    const key = type.toLowerCase();
    if (!this.listeners[key]) return;
    this.listeners[key] = this.listeners[key].filter(
      (entry) => entry.fn !== fn || entry.capture !== Boolean(capture)
    );
  }

  dispatchEvent(event: Record<string, unknown>): boolean {
    const ev = event as Record<string, unknown> & {
      type: string;
      target?: unknown;
      currentTarget?: unknown;
      defaultPrevented?: boolean;
      cancelBubble?: boolean;
      preventDefault?: () => void;
      stopPropagation?: () => void;
    };
    ev.target = ev.target || this;
    ev.defaultPrevented = false;
    ev.preventDefault = () => {
      ev.defaultPrevented = true;
    };
    ev.stopPropagation = () => {
      ev.cancelBubble = true;
    };

    const chain: MockElement[] = [];
    let cur: MockElement | null = this;
    while (cur) {
      chain.push(cur);
      cur = cur.parentNode;
    }

    const typeKey = String(ev.type || "").toLowerCase();
    // Capture phase
    for (let i = chain.length - 1; i >= 0; i--) {
      if (ev.cancelBubble) break;
      const el = chain[i];
      ev.currentTarget = el;
      const list = (el.listeners[typeKey] || []).filter((l) => l.capture);
      for (let j = 0; j < list.length; j++) {
        list[j].fn.call(el, ev);
      }
    }
    // Bubble phase
    for (let i = 0; i < chain.length; i++) {
      if (ev.cancelBubble) break;
      const el = chain[i];
      ev.currentTarget = el;
      const list = (el.listeners[typeKey] || []).filter((l) => !l.capture);
      for (let j = 0; j < list.length; j++) {
        list[j].fn.call(el, ev);
      }
    }
    return !ev.defaultPrevented;
  }

  click(): void {
    if (this.disabled) return;
    this.dispatchEvent({ type: "click", bubbles: true });
  }

  focus(): void {
    const prev = this.ownerDocument.activeElement;
    if (prev && prev !== this) {
      prev.dispatchEvent({ type: "focusout", relatedTarget: this });
    }
    this.ownerDocument.activeElement = this;
    this.dispatchEvent({ type: "focusin", relatedTarget: prev });
  }

  scrollIntoView(): void {}

  getBoundingClientRect(): RectBox {
    if (this.__rect) return this.__rect;
    // Provide deterministic fallback geometry if not explicitly laid out
    return { left: 100, top: 100, width: 180, height: 60 };
  }

  querySelectorAll(selector: string): MockElement[] {
    const groups = selector.split(",").map((s) => s.trim()).filter(Boolean);
    const out: MockElement[] = [];
    const seen = new Set<MockElement>();

    const walk = (node: MockElement) => {
      for (let i = 0; i < node.childNodes.length; i++) {
        const child = node.childNodes[i];
        if (child instanceof MockElement) {
          for (let g = 0; g < groups.length; g++) {
            if (matchesSelectorChain(child, groups[g], this) && !seen.has(child)) {
              seen.add(child);
              out.push(child);
              break;
            }
          }
          walk(child);
        }
      }
    };
    walk(this);
    return out;
  }

  querySelector(selector: string): MockElement | null {
    const all = this.querySelectorAll(selector);
    return all.length > 0 ? all[0] : null;
  }
}

function matchesSingleSelector(el: MockElement, sel: string): boolean {
  let remaining = sel.trim();
  if (!remaining) return false;

  // Attribute selector [key="val"] or [key]
  const attrMatch = remaining.match(/\[([^\]=]+)(?:="([^"]*)")?\]/);
  if (attrMatch) {
    const attrName = attrMatch[1].trim();
    const expected = attrMatch[2];
    const actual = el.getAttribute(attrName);
    if (actual === null) return false;
    if (expected !== undefined && actual !== expected) return false;
    remaining = remaining.replace(attrMatch[0], "");
  }

  // ID selector #id
  const idMatch = remaining.match(/#([A-Za-z0-9_-]+)/);
  if (idMatch) {
    if (el.id !== idMatch[1]) return false;
    remaining = remaining.replace(idMatch[0], "");
  }

  // Class selectors .cls
  const clsMatches = remaining.match(/\.[A-Za-z0-9_-]+/g);
  if (clsMatches) {
    const elClasses = el.className.split(/\s+/).filter(Boolean);
    for (let i = 0; i < clsMatches.length; i++) {
      const cls = clsMatches[i].slice(1);
      if (elClasses.indexOf(cls) === -1) return false;
      remaining = remaining.replace(clsMatches[i], "");
    }
  }

  // Tag selector
  const tag = remaining.trim();
  if (tag && tag !== "*" && el.localName !== tag.toLowerCase()) {
    return false;
  }
  return true;
}

function matchesSelectorChain(el: MockElement, chain: string, root: MockElement): boolean {
  const parts = chain.split(/\s+/).filter(Boolean);
  if (parts.length === 0) return false;
  if (!matchesSingleSelector(el, parts[parts.length - 1])) return false;
  if (parts.length === 1) return true;

  let cur: MockElement | null = el.parentNode;
  for (let i = parts.length - 2; i >= 0; i--) {
    let found = false;
    while (cur && cur !== root.parentNode) {
      if (matchesSingleSelector(cur, parts[i])) {
        found = true;
        cur = cur.parentNode;
        break;
      }
      cur = cur.parentNode;
    }
    if (!found) return false;
  }
  return true;
}

export class MockDocument {
  public documentElement: MockElement;
  public body: MockElement;
  public activeElement: MockElement | null = null;
  public hidden = false;
  public visibilityState = "visible";
  private docListeners: Record<string, Function[]> = {};

  constructor() {
    this.documentElement = new MockElement("html", this);
    this.body = new MockElement("body", this);
    this.documentElement.appendChild(this.body);
  }

  createElement(tagName: string): MockElement {
    return new MockElement(tagName, this);
  }

  createElementNS(ns: string, tagName: string): MockElement {
    return new MockElement(tagName, this, ns);
  }

  createTextNode(text: string): MockTextNode {
    return new MockTextNode(text, this);
  }

  getElementById(id: string): MockElement | null {
    return this.documentElement.querySelector("#" + id);
  }

  querySelector(selector: string): MockElement | null {
    return this.documentElement.querySelector(selector);
  }

  querySelectorAll(selector: string): MockElement[] {
    return this.documentElement.querySelectorAll(selector);
  }

  addEventListener(type: string, fn: Function): void {
    const key = type.toLowerCase();
    if (!this.docListeners[key]) this.docListeners[key] = [];
    this.docListeners[key].push(fn);
  }

  removeEventListener(type: string, fn: Function): void {
    const key = type.toLowerCase();
    if (!this.docListeners[key]) return;
    this.docListeners[key] = this.docListeners[key].filter((f) => f !== fn);
  }

  dispatchEvent(event: Record<string, unknown>): void {
    const key = String(event.type || "").toLowerCase();
    const ev = event as Record<string, unknown> & {
      defaultPrevented?: boolean;
      preventDefault?: () => void;
    };
    ev.defaultPrevented = false;
    ev.preventDefault = () => {
      ev.defaultPrevented = true;
    };
    const list = (this.docListeners[key] || []).slice();
    for (let i = 0; i < list.length; i++) {
      list[i](ev);
    }
  }
}

export class MemoryStorage {
  private map = new Map<string, string>();
  getItem(k: string): string | null {
    return this.map.has(k) ? this.map.get(k)! : null;
  }
  setItem(k: string, v: string): void {
    this.map.set(k, String(v));
  }
  removeItem(k: string): void {
    this.map.delete(k);
  }
  clear(): void {
    this.map.clear();
  }
}

export function installMockDom(options?: {
  serverUrl?: string;
  innerWidth?: number;
  innerHeight?: number;
  avplay?: Record<string, unknown>;
  onAppExit?: () => void;
}): {
  document: MockDocument;
  root: MockElement;
  storage: MemoryStorage;
  cleanup: () => void;
} {
  const prevDoc = (globalThis as Record<string, unknown>).document;
  const prevWin = (globalThis as Record<string, unknown>).window;
  const prevFetch = globalThis.fetch;

  const doc = new MockDocument();
  const root = doc.createElement("div");
  root.id = "app-root";
  doc.body.appendChild(root);

  const storage = new MemoryStorage();
  if (options && options.serverUrl) {
    storage.setItem("cs_tizen_server_url", options.serverUrl);
  }

  const win: Record<string, unknown> = {
    innerWidth: (options && options.innerWidth) || 1920,
    innerHeight: (options && options.innerHeight) || 1080,
    localStorage: storage,
    location: { protocol: "http:", hostname: "localhost", origin: (options && options.serverUrl) || "http://localhost:8095" },
    open: () => null,
    tizen: {
      tvinputdevice: { registerKeyBatch: () => {} },
      application: {
        getCurrentApplication: () => ({
          exit: () => {
            if (options && options.onAppExit) options.onAppExit();
          }
        })
      }
    }
  };
  if (options && options.avplay) {
    win.webapis = { avplay: options.avplay };
  }

  (globalThis as Record<string, unknown>).document = doc;
  (globalThis as Record<string, unknown>).window = win;

  return {
    document: doc,
    root,
    storage,
    cleanup: () => {
      (globalThis as Record<string, unknown>).document = prevDoc;
      (globalThis as Record<string, unknown>).window = prevWin;
      globalThis.fetch = prevFetch;
    }
  };
}

export async function flushPromises(ms = 15): Promise<void> {
  await new Promise((r) => setTimeout(r, ms));
}
