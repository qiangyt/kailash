///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: BUSL-1.1
///

export type SlotStatus = "PROVISIONED" | "ALLOCATED" | "FAILED";

export interface SlotCredentials {
  endpoint: string;
  username: string;
  password: string;
}

export interface SlotView {
  slotId: string;
  category: string;
  resourceName: string;
  endpoint: string;
  credentials: SlotCredentials | null;
  status: SlotStatus;
  managementUrl: string;
  expiresAt: string;
  ownerUsername: string;
  ownerNickName: string;
  callerApp: string;
  callerRun: string;
  createdAt: string;
}

export interface SnapshotView {
  snapshotId: string;
  slotId: string;
  createdAt: string;
}

export interface CategoryView {
  category: string;
  enabled: boolean;
  supportedVersions: string[];
  sdkVersion: string;
}

export interface UserView {
  id: string;
  username: string;
  nickName: string;
  role: "ROOT" | "USER";
  createdAt: string;
}

export interface PageView<T> {
  content: T[];
  page: {
    number: number;
    size: number;
    totalElements: number;
    totalPages: number;
  };
}

export const SLOT_STATUSES: readonly SlotStatus[] = ["PROVISIONED", "ALLOCATED", "FAILED"];
