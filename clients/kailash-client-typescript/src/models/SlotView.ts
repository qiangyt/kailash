import { mapValues } from '../runtime';
import type { SlotCredentials } from './SlotCredentials';
import {
    SlotCredentialsFromJSON,
    SlotCredentialsFromJSONTyped,
    SlotCredentialsToJSON,
    SlotCredentialsToJSONTyped,
} from './SlotCredentials';

export interface SlotView {

    callerApp?: string;

    callerRun?: string;

    category?: string;

    channelPrefix?: string;

    createdAt?: Date;

    credentials?: SlotCredentials;

    endpoint?: string;

    expiresAt?: Date;

    managementUrl?: string;

    ownerNickName?: string;

    ownerUsername?: string;

    provider?: boolean;

    resourceName?: string;

    site?: string;

    slotId?: string;

    status?: SlotViewStatusEnum;

    tenantId?: string;
}

export const SlotViewStatusEnum = {
    Allocating: 'ALLOCATING',
    Allocated: 'ALLOCATED',
    Provisioning: 'PROVISIONING',
    Provisioned: 'PROVISIONED',
    Failed: 'FAILED',
    Releasing: 'RELEASING',
    Snapshotting: 'SNAPSHOTTING',
    Restoring: 'RESTORING'
} as const;
export type SlotViewStatusEnum = typeof SlotViewStatusEnum[keyof typeof SlotViewStatusEnum];

export function instanceOfSlotView(value: object): value is SlotView {
    return true;
}

export function SlotViewFromJSON(json: any): SlotView {
    return SlotViewFromJSONTyped(json, false);
}

export function SlotViewFromJSONTyped(json: any, ignoreDiscriminator: boolean): SlotView {
    if (json == null) {
        return json;
    }
    return {

        'callerApp': json['callerApp'] == null ? undefined : json['callerApp'],
        'callerRun': json['callerRun'] == null ? undefined : json['callerRun'],
        'category': json['category'] == null ? undefined : json['category'],
        'channelPrefix': json['channelPrefix'] == null ? undefined : json['channelPrefix'],
        'createdAt': json['createdAt'] == null ? undefined : (new Date(json['createdAt'])),
        'credentials': json['credentials'] == null ? undefined : SlotCredentialsFromJSON(json['credentials']),
        'endpoint': json['endpoint'] == null ? undefined : json['endpoint'],
        'expiresAt': json['expiresAt'] == null ? undefined : (new Date(json['expiresAt'])),
        'managementUrl': json['managementUrl'] == null ? undefined : json['managementUrl'],
        'ownerNickName': json['ownerNickName'] == null ? undefined : json['ownerNickName'],
        'ownerUsername': json['ownerUsername'] == null ? undefined : json['ownerUsername'],
        'provider': json['provider'] == null ? undefined : json['provider'],
        'resourceName': json['resourceName'] == null ? undefined : json['resourceName'],
        'site': json['site'] == null ? undefined : json['site'],
        'slotId': json['slotId'] == null ? undefined : json['slotId'],
        'status': json['status'] == null ? undefined : json['status'],
        'tenantId': json['tenantId'] == null ? undefined : json['tenantId'],
    };
}

export function SlotViewToJSON(json: any): SlotView {
    return SlotViewToJSONTyped(json, false);
}

export function SlotViewToJSONTyped(value?: SlotView | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'callerApp': value['callerApp'],
        'callerRun': value['callerRun'],
        'category': value['category'],
        'channelPrefix': value['channelPrefix'],
        'createdAt': value['createdAt'] == null ? value['createdAt'] : value['createdAt'].toISOString(),
        'credentials': SlotCredentialsToJSON(value['credentials']),
        'endpoint': value['endpoint'],
        'expiresAt': value['expiresAt'] == null ? value['expiresAt'] : value['expiresAt'].toISOString(),
        'managementUrl': value['managementUrl'],
        'ownerNickName': value['ownerNickName'],
        'ownerUsername': value['ownerUsername'],
        'provider': value['provider'],
        'resourceName': value['resourceName'],
        'site': value['site'],
        'slotId': value['slotId'],
        'status': value['status'],
        'tenantId': value['tenantId'],
    };
}
