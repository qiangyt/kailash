///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: BUSL-1.1
///

import type {
  CategoryInfo,
  InstanceDescriptor,
  PagedModelSlotView,
  PagedModelSnapshot,
  PageMetadata,
  SlotView as GenSlotView,
  Snapshot as GenSnapshot,
  UserResponse,
} from "kailash-client-ts";
import type {
  CategoryView,
  InstanceView,
  PageView,
  SlotConnection,
  SlotCredentials,
  SlotView,
  SnapshotView,
  UserView,
} from "../lib/types";

function connectionOf(slot: GenSlotView): SlotConnection | null {
  const raw = (slot as { connection?: unknown }).connection;
  return raw === undefined || raw === null ? null : (raw as SlotConnection);
}

function urlsOf(slot: GenSlotView): Record<string, string> {
  const raw = (slot as { urls?: unknown }).urls;
  return raw === undefined || raw === null ? {} : { ...raw };
}

function iso(d: Date | undefined): string {
  return d === undefined ? "" : d.toISOString();
}

function toCredentials(slot: GenSlotView): SlotCredentials | null {
  const c = slot.credentials;
  if (c === undefined || c === null) {
    return null;
  }
  return {
    username: c.username ?? "",
    password: c.password ?? c.token ?? "",
  };
}

export function toViewSlot(slot: GenSlotView): SlotView {
  return {
    slotId: slot.slotId ?? "",
    category: slot.category ?? "",
    resourceName: slot.resourceName ?? "",
    connection: connectionOf(slot),
    urls: urlsOf(slot),
    credentials: toCredentials(slot),
    status: (slot.status ?? "FAILED") as SlotView["status"],
    expiresAt: iso(slot.expiresAt),
    ownerUsername: slot.ownerUsername ?? "",
    ownerNickName: slot.ownerNickName ?? "",
    callerApp: slot.callerApp ?? "",
    callerRun: slot.callerRun ?? "",
    createdAt: iso(slot.createdAt),
  };
}

export function toViewSnapshot(snap: GenSnapshot): SnapshotView {
  return {
    snapshotId: snap.snapshotId ?? "",
    slotId: snap.slotId ?? "",
    createdAt: iso(snap.createdAt),
  };
}

function toPageMeta(page: PageMetadata | undefined): PageView<unknown>["page"] {
  return {
    number: (page?.number ?? 0) + 1,
    size: page?.size ?? 20,
    totalElements: page?.totalElements ?? 0,
    totalPages: page?.totalPages ?? 0,
  };
}

export function toSlotsPage(model: PagedModelSlotView): PageView<SlotView> {
  return {
    content: (model.content ?? []).map(toViewSlot),
    page: toPageMeta(model.page),
  };
}

export function toSnapshotsPage(model: PagedModelSnapshot): PageView<SnapshotView> {
  return {
    content: (model.content ?? []).map(toViewSnapshot),
    page: toPageMeta(model.page),
  };
}

export function toViewCategory(info: CategoryInfo): CategoryView {
  return {
    category: info.category ?? "",
    enabled: info.enabled ?? false,
    supportedVersions: info.supportedVersions ?? [],
    sdkVersion: info.sdkVersion ?? "",
  };
}

export function toViewInstance(d: InstanceDescriptor): InstanceView {
  return {
    name: d.name ?? "",
    category: d.category ?? "",
    version: d.version ?? "",
    healthy: d.healthy ?? null,
    lastProbedAt: iso(d.lastProbedAt),
    gauges: d.gauges === undefined || d.gauges === null ? null : { ...d.gauges },
    lastProbeDetail: d.lastProbeDetail ?? null,
    activeSlots: d.activeSlots ?? null,
    capacity: d.capacity ?? null,
  };
}

export function toViewUser(user: UserResponse): UserView {
  return {
    id: user.id ?? "",
    username: user.username ?? "",
    nickName: user.nickName ?? "",
    role: (user.role === "ROOT" ? "ROOT" : "USER") as UserView["role"],
    createdAt: iso(user.createdAt),
  };
}
