import * as runtime from '../runtime';
import {
    type InstanceDescriptor,
    InstanceDescriptorFromJSON,
    InstanceDescriptorToJSON,
} from '../models/InstanceDescriptor';
import {
    type InstanceRegistration,
    InstanceRegistrationFromJSON,
    InstanceRegistrationToJSON,
} from '../models/InstanceRegistration';

export interface DeregisterInstanceRequest {
    category: string;
    name: string;
}

export interface ListInstancesRequest {
    category: string;
}

export interface RegisterInstanceRequest {
    category: string;
    name: string;
    instanceRegistration: InstanceRegistration;
}

export class InstanceControllerApi extends runtime.BaseAPI {

    async deregisterInstanceRequestOpts(requestParameters: DeregisterInstanceRequest): Promise<runtime.RequestOpts> {
        if (requestParameters['category'] == null) {
            throw new runtime.RequiredError(
                'category',
                'Required parameter "category" was null or undefined when calling deregisterInstance().'
            );
        }

        if (requestParameters['name'] == null) {
            throw new runtime.RequiredError(
                'name',
                'Required parameter "name" was null or undefined when calling deregisterInstance().'
            );
        }

        const queryParameters: any = {};

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/categories/{category}/instances/{name}`;
        urlPath = urlPath.replace('{category}', encodeURIComponent(String(requestParameters['category'])));
        urlPath = urlPath.replace('{name}', encodeURIComponent(String(requestParameters['name'])));

        return {
            path: urlPath,
            method: 'DELETE',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async deregisterInstanceRaw(requestParameters: DeregisterInstanceRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<void>> {
        const requestOptions = await this.deregisterInstanceRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.VoidApiResponse(response);
    }

    async deregisterInstance(requestParameters: DeregisterInstanceRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<void> {
        await this.deregisterInstanceRaw(requestParameters, initOverrides);
    }

    async listInstancesRequestOpts(requestParameters: ListInstancesRequest): Promise<runtime.RequestOpts> {
        if (requestParameters['category'] == null) {
            throw new runtime.RequiredError(
                'category',
                'Required parameter "category" was null or undefined when calling listInstances().'
            );
        }

        const queryParameters: any = {};

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/categories/{category}/instances`;
        urlPath = urlPath.replace('{category}', encodeURIComponent(String(requestParameters['category'])));

        return {
            path: urlPath,
            method: 'GET',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async listInstancesRaw(requestParameters: ListInstancesRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<Array<InstanceDescriptor>>> {
        const requestOptions = await this.listInstancesRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.JSONApiResponse(response, (jsonValue) => jsonValue.map(InstanceDescriptorFromJSON));
    }

    async listInstances(requestParameters: ListInstancesRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<Array<InstanceDescriptor>> {
        const response = await this.listInstancesRaw(requestParameters, initOverrides);
        return await response.value();
    }

    async registerInstanceRequestOpts(requestParameters: RegisterInstanceRequest): Promise<runtime.RequestOpts> {
        if (requestParameters['category'] == null) {
            throw new runtime.RequiredError(
                'category',
                'Required parameter "category" was null or undefined when calling registerInstance().'
            );
        }

        if (requestParameters['name'] == null) {
            throw new runtime.RequiredError(
                'name',
                'Required parameter "name" was null or undefined when calling registerInstance().'
            );
        }

        if (requestParameters['instanceRegistration'] == null) {
            throw new runtime.RequiredError(
                'instanceRegistration',
                'Required parameter "instanceRegistration" was null or undefined when calling registerInstance().'
            );
        }

        const queryParameters: any = {};

        const headerParameters: runtime.HTTPHeaders = {};

        headerParameters['Content-Type'] = 'application/json';

        let urlPath = `/api/categories/{category}/instances/{name}`;
        urlPath = urlPath.replace('{category}', encodeURIComponent(String(requestParameters['category'])));
        urlPath = urlPath.replace('{name}', encodeURIComponent(String(requestParameters['name'])));

        return {
            path: urlPath,
            method: 'PUT',
            headers: headerParameters,
            query: queryParameters,
            body: InstanceRegistrationToJSON(requestParameters['instanceRegistration']),
        };
    }

    async registerInstanceRaw(requestParameters: RegisterInstanceRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<InstanceDescriptor>> {
        const requestOptions = await this.registerInstanceRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.JSONApiResponse(response, (jsonValue) => InstanceDescriptorFromJSON(jsonValue));
    }

    async registerInstance(requestParameters: RegisterInstanceRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<InstanceDescriptor> {
        const response = await this.registerInstanceRaw(requestParameters, initOverrides);
        return await response.value();
    }

}
