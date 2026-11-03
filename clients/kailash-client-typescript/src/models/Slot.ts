import { mapValues } from '../runtime';
import type { InstanceDescriptor } from './InstanceDescriptor';
import {
    InstanceDescriptorFromJSON,
    InstanceDescriptorFromJSONTyped,
    InstanceDescriptorToJSON,
    InstanceDescriptorToJSONTyped,
} from './InstanceDescriptor';
import type { SlotCredentials } from './SlotCredentials';
import {
    SlotCredentialsFromJSON,
    SlotCredentialsFromJSONTyped,
    SlotCredentialsToJSON,
    SlotCredentialsToJSONTyped,
} from './SlotCredentials';

export interface Slot {

    category?: string;

    channelPrefix?: string;

    credentials?: SlotCredentials;

    endpoint?: string;

    expiresAt?: Date;

    instance?: InstanceDescriptor;

    managementUrl?: string;

    provider?: boolean;

    resourceName?: string;

    site?: string;

    slotId?: string;

    status?: SlotStatusEnum;

    tenantId?: string;
}

export const SlotStatusEnum = {
    Allocating: 'ALLOCATING',
    Allocated: 'ALLOCATED',
    Provisioning: 'PROVISIONING',
    Provisioned: 'PROVISIONED',
    Failed: 'FAILED',
    Releasing: 'RELEASING',
    Snapshotting: 'SNAPSHOTTING',
    Restoring: 'RESTORING'
} as const;
export type SlotStatusEnum = typeof SlotStatusEnum[keyof typeof SlotStatusEnum];

export function instanceOfSlot(value: object): value is Slot {
    return true;
}

export function SlotFromJSON(json: any): Slot {
    return SlotFromJSONTyped(json, false);
}

export function SlotFromJSONTyped(json: any, ignoreDiscriminator: boolean): Slot {
    if (json == null) {
        return json;
    }
    return {

        'category': json['category'] == null ? undefined : json['category'],
        'channelPrefix': json['channelPrefix'] == null ? undefined : json['channelPrefix'],
        'credentials': json['credentials'] == null ? undefined : SlotCredentialsFromJSON(json['credentials']),
        'endpoint': json['endpoint'] == null ? undefined : json['endpoint'],
        'expiresAt': json['expiresAt'] == null ? undefined : (new Date(json['expiresAt'])),
        'instance': json['instance'] == null ? undefined : InstanceDescriptorFromJSON(json['instance']),
        'managementUrl': json['managementUrl'] == null ? undefined : json['managementUrl'],
        'provider': json['provider'] == null ? undefined : json['provider'],
        'resourceName': json['resourceName'] == null ? undefined : json['resourceName'],
        'site': json['site'] == null ? undefined : json['site'],
        'slotId': json['slotId'] == null ? undefined : json['slotId'],
        'status': json['status'] == null ? undefined : json['status'],
        'tenantId': json['tenantId'] == null ? undefined : json['tenantId'],
    };
}

export function SlotToJSON(json: any): Slot {
    return SlotToJSONTyped(json, false);
}

export function SlotToJSONTyped(value?: Slot | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'category': value['category'],
        'channelPrefix': value['channelPrefix'],
        'credentials': SlotCredentialsToJSON(value['credentials']),
        'endpoint': value['endpoint'],
        'expiresAt': value['expiresAt'] == null ? value['expiresAt'] : value['expiresAt'].toISOString(),
        'instance': InstanceDescriptorToJSON(value['instance']),
        'managementUrl': value['managementUrl'],
        'provider': value['provider'],
        'resourceName': value['resourceName'],
        'site': value['site'],
        'slotId': value['slotId'],
        'status': value['status'],
        'tenantId': value['tenantId'],
    };
}
