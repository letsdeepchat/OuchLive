import { loadConfig } from "./config.ts";
import { RazorpayProvider } from "./payments.ts";
import { createApp } from "./server.ts";
import { Store } from "./store.ts";

const config = loadConfig();
const store = new Store(config.dbPath);
const provider = config.razorpay ? new RazorpayProvider(config.razorpay) : null;
if (!provider) {
  console.warn("Payments disabled: set RAZORPAY_KEY_ID, RAZORPAY_KEY_SECRET and RAZORPAY_WEBHOOK_SECRET to enable top-ups.");
}
if (!config.turnUrls.length || !config.turnSecret) {
  console.warn("No TURN server configured: audio/video may fail between phones on mobile data. Set TURN_URLS and TURN_SECRET.");
}

const app = createApp(store, config, provider);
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
