import assert from "node:assert/strict";
import test from "node:test";
import { readBoundedJsonObject } from "../supabase/functions/_shared/bounded_json_body.mjs";
const req = (stream, headers = {}) => new Request("https://example.test/verify", { method: "POST", body: stream, headers, duplex: "half" });

test("parses chunked JSON and releases the reader", async () => {
  const stream = new ReadableStream({ start(c) { c.enqueue(new TextEncoder().encode('{"action":')); c.enqueue(new TextEncoder().encode('"verify"}')); c.close(); } });
  assert.deepEqual(await readBoundedJsonObject(req(stream), 64), { action: "verify" });
  assert.equal(stream.locked, false);
});

test("cancels oversized streams and releases the reader", async () => {
  let cancelled = false;
  const stream = new ReadableStream({ pull(c) { c.enqueue(new Uint8Array(8)); }, cancel() { cancelled = true; } });
  assert.equal(await readBoundedJsonObject(req(stream), 7), null);
  assert.equal(cancelled, true);
  assert.equal(stream.locked, false);
});

test("rejects declared oversized bodies without reading", async () => {
  const stream = new ReadableStream({ pull() { throw new Error("must not read"); } });
  assert.equal(await readBoundedJsonObject(req(stream, { "content-length": "100" }), 10), null);
  assert.equal(stream.locked, false);
});

test("contains stream read errors and releases the reader", async () => {
  const stream = new ReadableStream({ start(c) { c.error(new Error("synthetic read failure")); } });
  assert.equal(await readBoundedJsonObject(req(stream), 64), null);
  assert.equal(stream.locked, false);
});

test("rejects empty, malformed, invalid UTF-8, array, and scalar JSON", async () => {
  for (const bytes of [new Uint8Array(), new TextEncoder().encode("{"), new Uint8Array([255, 254]), new TextEncoder().encode("[]"), new TextEncoder().encode("42")]) {
    const stream = new ReadableStream({ start(c) { c.enqueue(bytes); c.close(); } });
    assert.equal(await readBoundedJsonObject(req(stream), 64), null);
    assert.equal(stream.locked, false);
  }
});
