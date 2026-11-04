import { api } from "./client";
import type { Page } from "./types";

export type TicketCategory = "BUG" | "SUGGESTION" | "OTHER";
export type TicketStatus = "OPEN" | "IN_PROGRESS" | "RESOLVED" | "CLOSED";
export interface SupportTicket {
  id: string;
  userId: string;
  userNickname: string;
  category: TicketCategory;
  title: string;
  pagePath: string | null;
  status: TicketStatus;
  version: number;
  messageCount: number;
  createdAt: string;
  updatedAt: string;
}
export interface SupportMessage {
  id: string;
  authorId: string;
  adminReply: boolean;
  content: string;
  fileIds: string[];
  status: TicketStatus | null;
  createdAt: string;
}
export interface TicketCreate {
  clientRequestId: string;
  category: TicketCategory;
  title: string;
  content: string;
  pagePath?: string;
  fileIds: string[];
}
export interface TicketReply {
  content: string;
  fileIds: string[];
  version: number;
  status?: TicketStatus;
}
export interface TicketFilter {
  status?: TicketStatus;
  category?: TicketCategory;
  keyword?: string;
  page: number;
  size: number;
}
const route = (admin: boolean) => (admin ? "/admin/tickets" : "/tickets");
export const createTicket = async (data: TicketCreate) =>
  await api.post<SupportTicket>("/tickets", data);
export const listTickets = async (filter: TicketFilter, admin = false) =>
  await api.get<Page<SupportTicket>>(route(admin), { params: filter });
export const getTicket = async (id: string, admin = false) =>
  await api.get<SupportTicket>(`${route(admin)}/${id}`);
export const getTicketMessages = async (id: string, page = 0, admin = false) =>
  await api.get<Page<SupportMessage>>(`${route(admin)}/${id}/messages`, {
    params: { page, size: 20 },
  });
export const replyTicket = async (
  id: string,
  data: TicketReply,
  admin = false,
) => await api.post<SupportTicket>(`${route(admin)}/${id}/replies`, data);
export const closeTicket = async (id: string, version: number) =>
  await api.post<SupportTicket>(`/tickets/${id}/close`, { version });
