import * as runtime from '../runtime';

export interface DeleteHatchetTenantBySlugRequest {
    slug: string;
}

export class HatchetAdminApi extends runtime.BaseAPI {

    async deleteHatchetTenantBySlugRequestOpts(requestParameters: DeleteHatchetTenantBySlugRequest): Promise<runtime.RequestOpts> {
        if (requestParameters['slug'] == null) {
            throw new runtime.RequiredError(
                'slug',
                'Required parameter "slug" was null or undefined when calling deleteHatchetTenantBySlug().'
            );
        }

        const queryParameters: any = {};

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/admin/hatchet/tenants/{slug}`;
        urlPath = urlPath.replace('{slug}', encodeURIComponent(String(requestParameters['slug'])));

        return {
            path: urlPath,
            method: 'DELETE',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async deleteHatchetTenantBySlugRaw(requestParameters: DeleteHatchetTenantBySlugRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<void>> {
        const requestOptions = await this.deleteHatchetTenantBySlugRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.VoidApiResponse(response);
    }

    async deleteHatchetTenantBySlug(requestParameters: DeleteHatchetTenantBySlugRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<void> {
        await this.deleteHatchetTenantBySlugRaw(requestParameters, initOverrides);
    }

}
