/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';
import type { SeedEntry } from './SeedEntry';
import {
    SeedEntryFromJSON,
    SeedEntryFromJSONTyped,
    SeedEntryToJSON,
    SeedEntryToJSONTyped,
} from './SeedEntry';

export interface RedisNsSeedSpec {

    category?: string;

    empty?: boolean;

    entries?: Array<SeedEntry>;
}

export function instanceOfRedisNsSeedSpec(value: object): value is RedisNsSeedSpec {
    return true;
}

export function RedisNsSeedSpecFromJSON(json: any): RedisNsSeedSpec {
    return RedisNsSeedSpecFromJSONTyped(json, false);
}

export function RedisNsSeedSpecFromJSONTyped(json: any, ignoreDiscriminator: boolean): RedisNsSeedSpec {
    if (json == null) {
        return json;
    }
    return {

        'category': json['category'] == null ? undefined : json['category'],
        'empty': json['empty'] == null ? undefined : json['empty'],
        'entries': json['entries'] == null ? undefined : ((json['entries'] as Array<any>).map(SeedEntryFromJSON)),
    };
}

export function RedisNsSeedSpecToJSON(json: any): RedisNsSeedSpec {
    return RedisNsSeedSpecToJSONTyped(json, false);
}

export function RedisNsSeedSpecToJSONTyped(value?: RedisNsSeedSpec | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'category': value['category'],
        'empty': value['empty'],
        'entries': value['entries'] == null ? undefined : ((value['entries'] as Array<any>).map(SeedEntryToJSON)),
    };
}
