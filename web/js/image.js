// Downscale a picked/captured image to <= 1600 px (long edge) JPEG 0.85, honoring EXIF orientation. Matches PhotoCodec.
export async function toJpeg(file, maxEdge = 1600, quality = 0.85) {
  let bmp;
  try { bmp = await createImageBitmap(file, { imageOrientation: "from-image" }); }
  catch {
    bmp = await new Promise((resolve, reject) => {
      const img = new Image(); const url = URL.createObjectURL(file);
      img.onload = () => { URL.revokeObjectURL(url); resolve(img); };
      img.onerror = () => { URL.revokeObjectURL(url); reject(new Error("Could not read that image")); };
      img.src = url;
    });
  }
  const w0 = bmp.width, h0 = bmp.height;
  const s = Math.min(1, maxEdge / Math.max(w0, h0));
  const w = Math.max(1, Math.round(w0 * s)), hh = Math.max(1, Math.round(h0 * s));
  const canvas = document.createElement("canvas");
  canvas.width = w; canvas.height = hh;
  const ctx = canvas.getContext("2d");
  ctx.fillStyle = "#fff"; ctx.fillRect(0, 0, w, hh); // JPEG has no alpha
  ctx.drawImage(bmp, 0, 0, w, hh);
  bmp.close?.();
  return new Promise((resolve, reject) => canvas.toBlob((b) => (b ? resolve(b) : reject(new Error("Could not encode image"))), "image/jpeg", quality));
}
