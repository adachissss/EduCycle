/**
 * 客户端唯一 ID（幂等键 / 消息 clientMsgId 等）。
 * crypto.randomUUID 仅在安全上下文（HTTPS 或 localhost）可用；
 * 局域网 IP 走 HTTP 时不存在，回退到时间戳+随机串，保证跨访问方式行为一致。
 */
export function newId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 10)}-${Math.random().toString(36).slice(2, 10)}`;
}
