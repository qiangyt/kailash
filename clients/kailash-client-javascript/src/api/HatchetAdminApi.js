import ApiClient from "../ApiClient";

export default class HatchetAdminApi {

    constructor(apiClient) {
        this.apiClient = apiClient || ApiClient.instance;
    }

    deleteHatchetTenantBySlug(slug, callback) {
      let postBody = null;

      if (slug === undefined || slug === null) {
        throw new Error("Missing the required parameter 'slug' when calling deleteHatchetTenantBySlug");
      }

      let pathParams = {
        'slug': slug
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
        '/api/admin/hatchet/tenants/{slug}', 'DELETE',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

}
