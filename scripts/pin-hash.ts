// Makes the admin.pin_hash value for the FreshCoat site config.
//
//   bun scripts/pin-hash.ts
//
// Reads the PIN from stdin (so it stays out of shell history) and prints
// pbkdf2-sha256$<iterations>$<salt>$<hash>, which the app checks with
// PBKDF2WithHmacSHA256 (app/.../kiosk/PinHash.kt).

const ITERATIONS = 310_000;

const pin = (await Bun.stdin.text()).trim();
if (!/^\d{4,12}$/.test(pin)) {
  console.error('The PIN must be 4 to 12 digits.');
  process.exit(1);
}

const salt = crypto.getRandomValues(new Uint8Array(16));
const key = await crypto.subtle.importKey('raw', new TextEncoder().encode(pin), 'PBKDF2', false, ['deriveBits']);
const bits = await crypto.subtle.deriveBits({ name: 'PBKDF2', hash: 'SHA-256', salt, iterations: ITERATIONS }, key, 256);

const b64 = (bytes: Uint8Array) => Buffer.from(bytes).toString('base64');
console.log(`pbkdf2-sha256$${ITERATIONS}$${b64(salt)}$${b64(new Uint8Array(bits))}`);
