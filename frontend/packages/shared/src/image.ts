/**
 * 图片上传前统一预处理（用户设备端完成，服务端按现有方式校验、保存和下发）。
 *
 * 规则：
 * - 适用范围：普通商品照片、头像（由调用点决定是否传入）
 * - 最长边限制 1920px，等比例缩小，小图不放大
 * - 压缩质量从 85 开始，逐步下调兼顾清晰度与体积
 * - 普通照片采用 JPEG；透明图片（PNG）保留 PNG
 * - 小于 300KB 且尺寸达标的文件直接上传原文件
 * - 压缩结果比原文件更大时，上传原文件
 *
 * 非 JPEG/PNG 格式（如 WebP、GIF）不处理，原样返回；现阶段不强制转换 WebP。
 */

/** 最长边像素上限。 */
const MAX_SIDE = 1920;
/** 跳过压缩的文件大小上限（字节）。 */
const SKIP_BYTES = 300 * 1024;
/** JPEG 起始质量。 */
const JPEG_QUALITY_START = 0.85;
/** JPEG 质量下限。 */
const JPEG_QUALITY_MIN = 0.6;
/** JPEG 每次下调步长。 */
const JPEG_QUALITY_STEP = 0.05;

/** 依次尝试的 JPEG 质量序列：从 85 起，每次降 5，最低 60。 */
function jpegQualities(): number[] {
  const list: number[] = [];
  for (let q = JPEG_QUALITY_START; q >= JPEG_QUALITY_MIN - 1e-9; q -= JPEG_QUALITY_STEP) {
    list.push(Number(q.toFixed(2)));
  }
  return list;
}

/** 读取图片原始尺寸；解码失败返回 null。 */
async function readSize(file: File): Promise<{ width: number; height: number } | null> {
  try {
    if (typeof createImageBitmap === 'function') {
      const bitmap = await createImageBitmap(file);
      const { width, height } = bitmap;
      bitmap.close();
      return width > 0 && height > 0 ? { width, height } : null;
    }
  } catch {
    // 继续走 <img> 兜底
  }
  try {
    const url = URL.createObjectURL(file);
    try {
      const img = new Image();
      await new Promise<void>((resolve, reject) => {
        img.onload = () => resolve();
        img.onerror = () => reject(new Error('image decode failed'));
        img.src = url;
      });
      return img.naturalWidth > 0 && img.naturalHeight > 0
        ? { width: img.naturalWidth, height: img.naturalHeight }
        : null;
    } finally {
      URL.revokeObjectURL(url);
    }
  } catch {
    return null;
  }
}

/** canvas 异步导出 Blob；失败返回 null。 */
function toBlob(canvas: HTMLCanvasElement, type: string, quality: number): Promise<Blob | null> {
  return new Promise((resolve) => {
    canvas.toBlob((blob) => resolve(blob), type, quality);
  });
}

/** 替换扩展名（保留点前原名，无扩展名则追加）。 */
function withExt(name: string, ext: string): string {
  const dot = name.lastIndexOf('.');
  const base = dot > 0 ? name.slice(0, dot) : name;
  return `${base}.${ext}`;
}

/**
 * 按统一规则压缩图片，返回可直接上传的 File。
 * 不满足压缩条件或压缩结果更大时原样返回。
 */
export async function compressImage(file: File): Promise<File> {
  if (file.type !== 'image/jpeg' && file.type !== 'image/png') return file;

  const size = await readSize(file);
  if (!size) return file;

  const maxSide = Math.max(size.width, size.height);
  if (maxSide <= MAX_SIDE && file.size < SKIP_BYTES) return file;

  const scale = Math.min(1, MAX_SIDE / maxSide);
  const width = Math.max(1, Math.round(size.width * scale));
  const height = Math.max(1, Math.round(size.height * scale));

  const canvas = document.createElement('canvas');
  canvas.width = width;
  canvas.height = height;
  const ctx = canvas.getContext('2d');
  if (!ctx) return file;

  const bitmap = await createImageBitmap(file).catch(() => null);
  if (!bitmap) return file;
  const isPng = file.type === 'image/png';
  if (!isPng) {
    // JPEG 无透明通道，透明区域先铺白底避免变黑
    ctx.fillStyle = '#ffffff';
    ctx.fillRect(0, 0, width, height);
  }
  ctx.imageSmoothingEnabled = true;
  ctx.imageSmoothingQuality = 'high';
  ctx.drawImage(bitmap, 0, 0, width, height);
  bitmap.close();

  const type = isPng ? 'image/png' : 'image/jpeg';
  // PNG 无损重编码质量参数无效，只试一次；JPEG 按质量序列递减
  const qualities = isPng ? [0] : jpegQualities();
  for (const quality of qualities) {
    const blob = await toBlob(canvas, type, quality);
    if (blob && blob.size < file.size) {
      return new File([blob], withExt(file.name, isPng ? 'png' : 'jpg'), { type });
    }
  }
  return file;
}
