import { mapValues } from '../runtime';
import type { SlotCredentials } from './SlotCredentials';
import {
    SlotCredentialsFromJSON,
    SlotCredentialsFromJSONTyped,
    SlotCredentialsToJSON,
    SlotCredentialsToJSONTyped,
} from './SlotCredentials';

export interface InstanceRegistration {

    adminCredentials?: SlotCredentials;

    attributes?: { [key: string]: string; };

    capacity: number;

    endpoint: string;

    managementUrl?: string;

    version?: string;
}

export function instanceOfInstanceRegistration(value: object): value is InstanceRegistration {
    if (!('capacity' in value) || value['capacity'] === undefined) return false;
    if (!('endpoint' in value) || value['endpoint'] === undefined) return false;
    return true;
}

export function InstanceRegistrationFromJSON(json: any): InstanceRegistration {
    return InstanceRegistrationFromJSONTyped(json, false);
}

export function InstanceRegistrationFromJSONTyped(json: any, ignoreDiscriminator: boolean): InstanceRegistration {
    if (json == null) {
        return json;
    }
    return {

        'adminCredentials': json['adminCredentials'] == null ? undefined : SlotCredentialsFromJSON(json['adminCredentials']),
        'attributes': json['attributes'] == null ? undefined : json['attributes'],
        'capacity': json['capacity'],
        'endpoint': json['endpoint'],
        'managementUrl': json['managementUrl'] == null ? undefined : json['managementUrl'],
        'version': json['version'] == null ? undefined : json['version'],
    };
}

export function InstanceRegistrationToJSON(json: any): InstanceRegistration {
    return InstanceRegistrationToJSONTyped(json, false);
}

export function InstanceRegistrationToJSONTyped(value?: InstanceRegistration | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'adminCredentials': SlotCredentialsToJSON(value['adminCredentials']),
        'attributes': value['attributes'],
        'capacity': value['capacity'],
        'endpoint': value['endpoint'],
        'managementUrl': value['managementUrl'],
        'version': value['version'],
    };
}
