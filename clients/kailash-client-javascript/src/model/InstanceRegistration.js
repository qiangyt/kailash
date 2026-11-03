import ApiClient from '../ApiClient';
import SlotCredentials from './SlotCredentials';

class InstanceRegistration {

    constructor(capacity, endpoint) {

        InstanceRegistration.initialize(this, capacity, endpoint);
    }

    static initialize(obj, capacity, endpoint) {
        obj['capacity'] = capacity;
        obj['endpoint'] = endpoint;
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new InstanceRegistration();

            if (data.hasOwnProperty('adminCredentials')) {
                obj['adminCredentials'] = SlotCredentials.constructFromObject(data['adminCredentials']);
            }
            if (data.hasOwnProperty('attributes')) {
                obj['attributes'] = ApiClient.convertToType(data['attributes'], {'String': 'String'});
            }
            if (data.hasOwnProperty('capacity')) {
                obj['capacity'] = ApiClient.convertToType(data['capacity'], 'Number');
            }
            if (data.hasOwnProperty('endpoint')) {
                obj['endpoint'] = ApiClient.convertToType(data['endpoint'], 'String');
            }
            if (data.hasOwnProperty('managementUrl')) {
                obj['managementUrl'] = ApiClient.convertToType(data['managementUrl'], 'String');
            }
            if (data.hasOwnProperty('version')) {
                obj['version'] = ApiClient.convertToType(data['version'], 'String');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        for (const property of InstanceRegistration.RequiredProperties) {
            if (!data.hasOwnProperty(property)) {
                throw new Error("The required field `" + property + "` is not found in the JSON data: " + JSON.stringify(data));
            }
        }

        if (data['adminCredentials']) {
          SlotCredentials.validateJSON(data['adminCredentials']);
        }

        if (data['endpoint'] && !(typeof data['endpoint'] === 'string' || data['endpoint'] instanceof String)) {
            throw new Error("Expected the field `endpoint` to be a primitive type in the JSON string but got " + data['endpoint']);
        }

        if (data['managementUrl'] && !(typeof data['managementUrl'] === 'string' || data['managementUrl'] instanceof String)) {
            throw new Error("Expected the field `managementUrl` to be a primitive type in the JSON string but got " + data['managementUrl']);
        }

        if (data['version'] && !(typeof data['version'] === 'string' || data['version'] instanceof String)) {
            throw new Error("Expected the field `version` to be a primitive type in the JSON string but got " + data['version']);
        }

        return true;
    }

}

InstanceRegistration.RequiredProperties = ["capacity", "endpoint"];

InstanceRegistration.prototype['adminCredentials'] = undefined;

InstanceRegistration.prototype['attributes'] = undefined;

InstanceRegistration.prototype['capacity'] = undefined;

InstanceRegistration.prototype['endpoint'] = undefined;

InstanceRegistration.prototype['managementUrl'] = undefined;

InstanceRegistration.prototype['version'] = undefined;

export default InstanceRegistration;
