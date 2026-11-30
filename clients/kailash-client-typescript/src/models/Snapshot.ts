/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface Snapshot {

    autoDeleteOnRelease?: boolean;

    createdAt?: Date;

    slotId?: string;

    snapshotId?: string;
}

export function instanceOfSnapshot(value: object): value is Snapshot {
    return true;
}

export function SnapshotFromJSON(json: any): Snapshot {
    return SnapshotFromJSONTyped(json, false);
}

export function SnapshotFromJSONTyped(json: any, ignoreDiscriminator: boolean): Snapshot {
    if (json == null) {
        return json;
    }
    return {

        'autoDeleteOnRelease': json['autoDeleteOnRelease'] == null ? undefined : json['autoDeleteOnRelease'],
        'createdAt': json['createdAt'] == null ? undefined : (new Date(json['createdAt'])),
        'slotId': json['slotId'] == null ? undefined : json['slotId'],
        'snapshotId': json['snapshotId'] == null ? undefined : json['snapshotId'],
    };
}

export function SnapshotToJSON(json: any): Snapshot {
    return SnapshotToJSONTyped(json, false);
}

export function SnapshotToJSONTyped(value?: Snapshot | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'autoDeleteOnRelease': value['autoDeleteOnRelease'],
        'createdAt': value['createdAt'] == null ? value['createdAt'] : value['createdAt'].toISOString(),
        'slotId': value['slotId'],
        'snapshotId': value['snapshotId'],
    };
}
