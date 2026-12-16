/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface PgSeedSpec {

    category?: string;

    empty?: boolean;

    seedSql?: Array<string>;
}

export function instanceOfPgSeedSpec(value: object): value is PgSeedSpec {
    return true;
}

export function PgSeedSpecFromJSON(json: any): PgSeedSpec {
    return PgSeedSpecFromJSONTyped(json, false);
}

export function PgSeedSpecFromJSONTyped(json: any, ignoreDiscriminator: boolean): PgSeedSpec {
    if (json == null) {
        return json;
    }
    return {

        'category': json['category'] == null ? undefined : json['category'],
        'empty': json['empty'] == null ? undefined : json['empty'],
        'seedSql': json['seedSql'] == null ? undefined : json['seedSql'],
    };
}

export function PgSeedSpecToJSON(json: any): PgSeedSpec {
    return PgSeedSpecToJSONTyped(json, false);
}

export function PgSeedSpecToJSONTyped(value?: PgSeedSpec | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'category': value['category'],
        'empty': value['empty'],
        'seedSql': value['seedSql'],
    };
}
