import { h, render } from "preact";
import { App } from "./components/App";

function mountApp() {
  const root = document.getElementById("app-root");
  if (root) {
    render(h(App, null), root);
  }
}

if (document.readyState === "loading") {
  window.addEventListener("DOMContentLoaded", mountApp);
} else {
  mountApp();
}
