import ApiClient from '../ApiClient';
import InstanceDescriptor from './InstanceDescriptor';
import SlotCredentials from './SlotCredentials';

class Slot {

    constructor() {

        Slot.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new Slot();

            if (data.hasOwnProperty('category')) {
                obj['category'] = ApiClient.convertToType(data['category'], 'String');
            }
            if (data.hasOwnProperty('channelPrefix')) {
                obj['channelPrefix'] = ApiClient.convertToType(data['channelPrefix'], 'String');
            }
            if (data.hasOwnProperty('credentials')) {
                obj['credentials'] = SlotCredentials.constructFromObject(data['credentials']);
            }
            if (data.hasOwnProperty('endpoint')) {
                obj['endpoint'] = ApiClient.convertToType(data['endpoint'], 'String');
            }
            if (data.hasOwnProperty('expiresAt')) {
                obj['expiresAt'] = ApiClient.convertToType(data['expiresAt'], 'Date');
            }
            if (data.hasOwnProperty('instance')) {
                obj['instance'] = InstanceDescriptor.constructFromObject(data['instance']);
            }
            if (data.hasOwnProperty('managementUrl')) {
                obj['managementUrl'] = ApiClient.convertToType(data['managementUrl'], 'String');
            }
            if (data.hasOwnProperty('provider')) {
                obj['provider'] = ApiClient.convertToType(data['provider'], 'Boolean');
            }
            if (data.hasOwnProperty('resourceName')) {
                obj['resourceName'] = ApiClient.convertToType(data['resourceName'], 'String');
            }
            if (data.hasOwnProperty('site')) {
                obj['site'] = ApiClient.convertToType(data['site'], 'String');
            }
            if (data.hasOwnProperty('slotId')) {
                obj['slotId'] = ApiClient.convertToType(data['slotId'], 'String');
            }
            if (data.hasOwnProperty('status')) {
                obj['status'] = ApiClient.convertToType(data['status'], 'String');
            }
            if (data.hasOwnProperty('tenantId')) {
                obj['tenantId'] = ApiClient.convertToType(data['tenantId'], 'String');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (data['category'] && !(typeof data['category'] === 'string' || data['category'] instanceof String)) {
            throw new Error("Expected the field `category` to be a primitive type in the JSON string but got " + data['category']);
        }

        if (data['channelPrefix'] && !(typeof data['channelPrefix'] === 'string' || data['channelPrefix'] instanceof String)) {
            throw new Error("Expected the field `channelPrefix` to be a primitive type in the JSON string but got " + data['channelPrefix']);
        }

        if (data['credentials']) {
          SlotCredentials.validateJSON(data['credentials']);
        }

        if (data['endpoint'] && !(typeof data['endpoint'] === 'string' || data['endpoint'] instanceof String)) {
            throw new Error("Expected the field `endpoint` to be a primitive type in the JSON string but got " + data['endpoint']);
        }

        if (data['instance']) {
          InstanceDescriptor.validateJSON(data['instance']);
        }

        if (data['managementUrl'] && !(typeof data['managementUrl'] === 'string' || data['managementUrl'] instanceof String)) {
            throw new Error("Expected the field `managementUrl` to be a primitive type in the JSON string but got " + data['managementUrl']);
        }

        if (data['resourceName'] && !(typeof data['resourceName'] === 'string' || data['resourceName'] instanceof String)) {
            throw new Error("Expected the field `resourceName` to be a primitive type in the JSON string but got " + data['resourceName']);
        }

        if (data['site'] && !(typeof data['site'] === 'string' || data['site'] instanceof String)) {
            throw new Error("Expected the field `site` to be a primitive type in the JSON string but got " + data['site']);
        }

        if (data['slotId'] && !(typeof data['slotId'] === 'string' || data['slotId'] instanceof String)) {
            throw new Error("Expected the field `slotId` to be a primitive type in the JSON string but got " + data['slotId']);
        }

        if (data['status'] && !(typeof data['status'] === 'string' || data['status'] instanceof String)) {
            throw new Error("Expected the field `status` to be a primitive type in the JSON string but got " + data['status']);
        }

        if (data['tenantId'] && !(typeof data['tenantId'] === 'string' || data['tenantId'] instanceof String)) {
            throw new Error("Expected the field `tenantId` to be a primitive type in the JSON string but got " + data['tenantId']);
        }

        return true;
    }

}

Slot.prototype['category'] = undefined;

Slot.prototype['channelPrefix'] = undefined;

Slot.prototype['credentials'] = undefined;

Slot.prototype['endpoint'] = undefined;

Slot.prototype['expiresAt'] = undefined;

Slot.prototype['instance'] = undefined;

Slot.prototype['managementUrl'] = undefined;

Slot.prototype['provider'] = undefined;

Slot.prototype['resourceName'] = undefined;

Slot.prototype['site'] = undefined;

Slot.prototype['slotId'] = undefined;

Slot.prototype['status'] = undefined;

Slot.prototype['tenantId'] = undefined;

Slot['StatusEnum'] = {

    "ALLOCATING": "ALLOCATING",

    "ALLOCATED": "ALLOCATED",

    "PROVISIONING": "PROVISIONING",

    "PROVISIONED": "PROVISIONED",

    "FAILED": "FAILED",

    "RELEASING": "RELEASING",

    "SNAPSHOTTING": "SNAPSHOTTING",

    "RESTORING": "RESTORING"
};

export default Slot;
