// Drive REST v3 client for the hidden appDataFolder space (port of sync/RemoteFiles.kt DriveClient).
const API = "https://www.googleapis.com/drive/v3";
const UPLOAD = "https://www.googleapis.com/upload/drive/v3";
const FIELDS = "id,name,modifiedTime,version,md5Checksum";

export class DriveHttpError extends Error {
  constructor(code, text) { super(`Drive error ${code}: ${text}`); this.code = code; }
}
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

export class DriveClient {
  /** tokens = { token(): Promise<string>, invalidate(token): void } */
  constructor(tokens, fetchFn = (...a) => fetch(...a)) { this.tokens = tokens; this.fetch = fetchFn; }

  async list() {
    const out = [];
    let page = null;
    do {
      const url = `${API}/files?spaces=appDataFolder&pageSize=1000&fields=${encodeURIComponent("nextPageToken,files(" + FIELDS + ")")}` +
        (page ? `&pageToken=${encodeURIComponent(page)}` : "");
      const r = await (await this.send(url)).json();
      out.push(...(r.files ?? []));
      page = r.nextPageToken ?? null;
    } while (page);
    return out;
  }

  async download(id) { return (await this.send(`${API}/files/${id}?alt=media`)).arrayBuffer(); }
  async downloadText(id) { return (await this.send(`${API}/files/${id}?alt=media`)).text(); }

  /** Multipart create inside appDataFolder. bytes: string | Blob | ArrayBuffer. */
  async create(name, mime, bytes) {
    const boundary = "pantry" + Math.random().toString(36).slice(2) + Date.now().toString(36);
    const meta = JSON.stringify({ name, parents: ["appDataFolder"] });
    const body = new Blob([
      `--${boundary}\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n${meta}\r\n`,
      `--${boundary}\r\nContent-Type: ${mime}\r\n\r\n`, bytes, `\r\n--${boundary}--`,
    ]);
    const r = await this.send(`${UPLOAD}/files?uploadType=multipart&fields=${encodeURIComponent(FIELDS)}`,
      { method: "POST", headers: { "Content-Type": `multipart/related; boundary=${boundary}` }, body });
    return r.json();
  }

  async update(id, mime, bytes) {
    const r = await this.send(`${UPLOAD}/files/${id}?uploadType=media&fields=${encodeURIComponent(FIELDS)}`,
      { method: "PATCH", headers: { "Content-Type": mime }, body: new Blob([bytes]) });
    return r.json();
  }

  async delete(id) {
    try { await this.send(`${API}/files/${id}`, { method: "DELETE" }); } catch (e) { if (e.code !== 404) throw e; }
  }

  /** Authenticated fetch with one token refresh on 401 and backoff (3 tries) on 429/5xx/network errors. */
  async send(url, init = {}) {
    let refreshed = false, attempt = 0;
    for (;;) {
      const token = await this.tokens.token();
      let resp;
      try {
        resp = await this.fetch(url, { ...init, headers: { ...(init.headers ?? {}), Authorization: `Bearer ${token}` }, cache: "no-store" });
      } catch (e) {
        if (++attempt >= 3) throw e;
        await sleep(1000 * attempt);
        continue;
      }
      if (resp.ok) return resp;
      const text = (await resp.text().catch(() => "")).slice(0, 300);
      if (resp.status === 401 && !refreshed) { refreshed = true; this.tokens.invalidate(token); continue; }
      if ((resp.status === 429 || resp.status >= 500) && ++attempt < 3) { await sleep(1000 << attempt); continue; }
      throw new DriveHttpError(resp.status, text);
    }
  }
}
