import ApiClient from '../ApiClient';

class Snapshot {

    constructor() {

        Snapshot.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new Snapshot();

            if (data.hasOwnProperty('autoDeleteOnRelease')) {
                obj['autoDeleteOnRelease'] = ApiClient.convertToType(data['autoDeleteOnRelease'], 'Boolean');
            }
            if (data.hasOwnProperty('createdAt')) {
                obj['createdAt'] = ApiClient.convertToType(data['createdAt'], 'Date');
            }
            if (data.hasOwnProperty('slotId')) {
                obj['slotId'] = ApiClient.convertToType(data['slotId'], 'String');
            }
            if (data.hasOwnProperty('snapshotId')) {
                obj['snapshotId'] = ApiClient.convertToType(data['snapshotId'], 'String');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (data['slotId'] && !(typeof data['slotId'] === 'string' || data['slotId'] instanceof String)) {
            throw new Error("Expected the field `slotId` to be a primitive type in the JSON string but got " + data['slotId']);
        }

        if (data['snapshotId'] && !(typeof data['snapshotId'] === 'string' || data['snapshotId'] instanceof String)) {
            throw new Error("Expected the field `snapshotId` to be a primitive type in the JSON string but got " + data['snapshotId']);
        }

        return true;
    }

}

Snapshot.prototype['autoDeleteOnRelease'] = undefined;

Snapshot.prototype['createdAt'] = undefined;

Snapshot.prototype['slotId'] = undefined;

Snapshot.prototype['snapshotId'] = undefined;

export default Snapshot;
