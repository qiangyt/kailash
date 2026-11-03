import ApiClient from "../ApiClient";
import InstanceDescriptor from '../model/InstanceDescriptor';
import InstanceRegistration from '../model/InstanceRegistration';

export default class InstanceControllerApi {

    constructor(apiClient) {
        this.apiClient = apiClient || ApiClient.instance;
    }

    deregisterInstance(category, name, callback) {
      let postBody = null;

      if (category === undefined || category === null) {
        throw new Error("Missing the required parameter 'category' when calling deregisterInstance");
      }

      if (name === undefined || name === null) {
        throw new Error("Missing the required parameter 'name' when calling deregisterInstance");
      }

      let pathParams = {
        'category': category,
        'name': name
      };
      let queryParams = {
      };
      let headerParams = {
      };
      let formParams = {
      };

      let authNames = [];
      let contentTypes = [];
      let accepts = [];
      let returnType = null;
      return this.apiClient.callApi(
        '/api/categories/{category}/instances/{name}', 'DELETE',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

    listInstances(category, callback) {
      let postBody = null;

      if (category === undefined || category === null) {
        throw new Error("Missing the required parameter 'category' when calling listInstances");
      }

      let pathParams = {
        'category': category
      };
      let queryParams = {
      };
      let headerParams = {
      };
      let formParams = {
      };

      let authNames = [];
      let contentTypes = [];
      let accepts = ['*/*'];
      let returnType = [InstanceDescriptor];
      return this.apiClient.callApi(
        '/api/categories/{category}/instances', 'GET',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

    registerInstance(category, name, instanceRegistration, callback) {
      let postBody = instanceRegistration;

      if (category === undefined || category === null) {
        throw new Error("Missing the required parameter 'category' when calling registerInstance");
      }

      if (name === undefined || name === null) {
        throw new Error("Missing the required parameter 'name' when calling registerInstance");
      }

      if (instanceRegistration === undefined || instanceRegistration === null) {
        throw new Error("Missing the required parameter 'instanceRegistration' when calling registerInstance");
      }

      let pathParams = {
        'category': category,
        'name': name
      };
      let queryParams = {
      };
      let headerParams = {
      };
      let formParams = {
      };

      let authNames = [];
      let contentTypes = ['application/json'];
      let accepts = ['*/*'];
      let returnType = InstanceDescriptor;
      return this.apiClient.callApi(
        '/api/categories/{category}/instances/{name}', 'PUT',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

}
