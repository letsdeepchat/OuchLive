import { loadConfig } from "./config.ts";
import { MediaStore } from "./media.ts";
import { RazorpayProvider } from "./payments.ts";
import { createApp } from "./server.ts";
import { Store } from "./store.ts";

const config = loadConfig();
const store = new Store(config.dbPath);
const provider = config.razorpay ? new RazorpayProvider(config.razorpay) : null;
if (!provider) {
  console.warn("Payments disabled: set RAZORPAY_KEY_ID, RAZORPAY_KEY_SECRET and RAZORPAY_WEBHOOK_SECRET to enable top-ups.");
}
if (!config.turnUrls.length || !(config.turnSecret || (config.turnUsername && config.turnCredential))) {
  console.warn(
    "No TURN server configured: audio/video may fail between phones on mobile data. " +
      "Set TURN_URLS plus TURN_SECRET (coturn) or TURN_USERNAME and TURN_CREDENTIAL (hosted TURN).",
  );
}

const media = new MediaStore(config.mediaDir);
const app = createApp(store, config, provider, {}, media);
app.server.listen(config.port, () => console.log(`OuchLive server listening on :${config.port}`));

let stopping = false;
for (const signal of ["SIGINT", "SIGTERM"] as const) {
  process.on(signal, async () => {
    if (stopping) return;
    stopping = true;
    console.log(`${signal}: ending sessions and shutting down`);
    await app.close();
    store.close();
    process.exit(0);
  });
}
