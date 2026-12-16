/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface MysqlSeedSpec {

    category?: string;

    empty?: boolean;

    seedSql?: Array<string>;
}

export function instanceOfMysqlSeedSpec(value: object): value is MysqlSeedSpec {
    return true;
}

export function MysqlSeedSpecFromJSON(json: any): MysqlSeedSpec {
    return MysqlSeedSpecFromJSONTyped(json, false);
}

export function MysqlSeedSpecFromJSONTyped(json: any, ignoreDiscriminator: boolean): MysqlSeedSpec {
    if (json == null) {
        return json;
    }
    return {

        'category': json['category'] == null ? undefined : json['category'],
        'empty': json['empty'] == null ? undefined : json['empty'],
        'seedSql': json['seedSql'] == null ? undefined : json['seedSql'],
    };
}

export function MysqlSeedSpecToJSON(json: any): MysqlSeedSpec {
    return MysqlSeedSpecToJSONTyped(json, false);
}

export function MysqlSeedSpecToJSONTyped(value?: MysqlSeedSpec | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'category': value['category'],
        'empty': value['empty'],
        'seedSql': value['seedSql'],
    };
}
