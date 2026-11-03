package kailashclient

import (
	"encoding/json"
	"time"
)

var _ MappedNullable = &Slot{}

type Slot struct {
	Category      *string             `json:"category,omitempty"`
	ChannelPrefix *string             `json:"channelPrefix,omitempty"`
	Credentials   *SlotCredentials    `json:"credentials,omitempty"`
	Endpoint      *string             `json:"endpoint,omitempty"`
	ExpiresAt     *time.Time          `json:"expiresAt,omitempty"`
	Instance      *InstanceDescriptor `json:"instance,omitempty"`
	ManagementUrl *string             `json:"managementUrl,omitempty"`
	Provider      *bool               `json:"provider,omitempty"`
	ResourceName  *string             `json:"resourceName,omitempty"`
	Site          *string             `json:"site,omitempty"`
	SlotId        *string             `json:"slotId,omitempty"`
	Status        *string             `json:"status,omitempty"`
	TenantId      *string             `json:"tenantId,omitempty"`
}

func NewSlot() *Slot {
	this := Slot{}
	return &this
}

func NewSlotWithDefaults() *Slot {
	this := Slot{}
	return &this
}

func (o *Slot) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *Slot) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *Slot) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *Slot) SetCategory(v string) {
	o.Category = &v
}

func (o *Slot) GetChannelPrefix() string {
	if o == nil || IsNil(o.ChannelPrefix) {
		var ret string
		return ret
	}
	return *o.ChannelPrefix
}

func (o *Slot) GetChannelPrefixOk() (*string, bool) {
	if o == nil || IsNil(o.ChannelPrefix) {
		return nil, false
	}
	return o.ChannelPrefix, true
}

func (o *Slot) HasChannelPrefix() bool {
	if o != nil && !IsNil(o.ChannelPrefix) {
		return true
	}

	return false
}

func (o *Slot) SetChannelPrefix(v string) {
	o.ChannelPrefix = &v
}

func (o *Slot) GetCredentials() SlotCredentials {
	if o == nil || IsNil(o.Credentials) {
		var ret SlotCredentials
		return ret
	}
	return *o.Credentials
}

func (o *Slot) GetCredentialsOk() (*SlotCredentials, bool) {
	if o == nil || IsNil(o.Credentials) {
		return nil, false
	}
	return o.Credentials, true
}

func (o *Slot) HasCredentials() bool {
	if o != nil && !IsNil(o.Credentials) {
		return true
	}

	return false
}

func (o *Slot) SetCredentials(v SlotCredentials) {
	o.Credentials = &v
}

func (o *Slot) GetEndpoint() string {
	if o == nil || IsNil(o.Endpoint) {
		var ret string
		return ret
	}
	return *o.Endpoint
}

func (o *Slot) GetEndpointOk() (*string, bool) {
	if o == nil || IsNil(o.Endpoint) {
		return nil, false
	}
	return o.Endpoint, true
}

func (o *Slot) HasEndpoint() bool {
	if o != nil && !IsNil(o.Endpoint) {
		return true
	}

	return false
}

func (o *Slot) SetEndpoint(v string) {
	o.Endpoint = &v
}

func (o *Slot) GetExpiresAt() time.Time {
	if o == nil || IsNil(o.ExpiresAt) {
		var ret time.Time
		return ret
	}
	return *o.ExpiresAt
}

func (o *Slot) GetExpiresAtOk() (*time.Time, bool) {
	if o == nil || IsNil(o.ExpiresAt) {
		return nil, false
	}
	return o.ExpiresAt, true
}

func (o *Slot) HasExpiresAt() bool {
	if o != nil && !IsNil(o.ExpiresAt) {
		return true
	}

	return false
}

func (o *Slot) SetExpiresAt(v time.Time) {
	o.ExpiresAt = &v
}

func (o *Slot) GetInstance() InstanceDescriptor {
	if o == nil || IsNil(o.Instance) {
		var ret InstanceDescriptor
		return ret
	}
	return *o.Instance
}

func (o *Slot) GetInstanceOk() (*InstanceDescriptor, bool) {
	if o == nil || IsNil(o.Instance) {
		return nil, false
	}
	return o.Instance, true
}

func (o *Slot) HasInstance() bool {
	if o != nil && !IsNil(o.Instance) {
		return true
	}

	return false
}

func (o *Slot) SetInstance(v InstanceDescriptor) {
	o.Instance = &v
}

func (o *Slot) GetManagementUrl() string {
	if o == nil || IsNil(o.ManagementUrl) {
		var ret string
		return ret
	}
	return *o.ManagementUrl
}

func (o *Slot) GetManagementUrlOk() (*string, bool) {
	if o == nil || IsNil(o.ManagementUrl) {
		return nil, false
	}
	return o.ManagementUrl, true
}

func (o *Slot) HasManagementUrl() bool {
	if o != nil && !IsNil(o.ManagementUrl) {
		return true
	}

	return false
}

func (o *Slot) SetManagementUrl(v string) {
	o.ManagementUrl = &v
}

func (o *Slot) GetProvider() bool {
	if o == nil || IsNil(o.Provider) {
		var ret bool
		return ret
	}
	return *o.Provider
}

func (o *Slot) GetProviderOk() (*bool, bool) {
	if o == nil || IsNil(o.Provider) {
		return nil, false
	}
	return o.Provider, true
}

func (o *Slot) HasProvider() bool {
	if o != nil && !IsNil(o.Provider) {
		return true
	}

	return false
}

func (o *Slot) SetProvider(v bool) {
	o.Provider = &v
}

func (o *Slot) GetResourceName() string {
	if o == nil || IsNil(o.ResourceName) {
		var ret string
		return ret
	}
	return *o.ResourceName
}

func (o *Slot) GetResourceNameOk() (*string, bool) {
	if o == nil || IsNil(o.ResourceName) {
		return nil, false
	}
	return o.ResourceName, true
}

func (o *Slot) HasResourceName() bool {
	if o != nil && !IsNil(o.ResourceName) {
		return true
	}

	return false
}

func (o *Slot) SetResourceName(v string) {
	o.ResourceName = &v
}

func (o *Slot) GetSite() string {
	if o == nil || IsNil(o.Site) {
		var ret string
		return ret
	}
	return *o.Site
}

func (o *Slot) GetSiteOk() (*string, bool) {
	if o == nil || IsNil(o.Site) {
		return nil, false
	}
	return o.Site, true
}

func (o *Slot) HasSite() bool {
	if o != nil && !IsNil(o.Site) {
		return true
	}

	return false
}

func (o *Slot) SetSite(v string) {
	o.Site = &v
}

func (o *Slot) GetSlotId() string {
	if o == nil || IsNil(o.SlotId) {
		var ret string
		return ret
	}
	return *o.SlotId
}

func (o *Slot) GetSlotIdOk() (*string, bool) {
	if o == nil || IsNil(o.SlotId) {
		return nil, false
	}
	return o.SlotId, true
}

func (o *Slot) HasSlotId() bool {
	if o != nil && !IsNil(o.SlotId) {
		return true
	}

	return false
}

func (o *Slot) SetSlotId(v string) {
	o.SlotId = &v
}

func (o *Slot) GetStatus() string {
	if o == nil || IsNil(o.Status) {
		var ret string
		return ret
	}
	return *o.Status
}

func (o *Slot) GetStatusOk() (*string, bool) {
	if o == nil || IsNil(o.Status) {
		return nil, false
	}
	return o.Status, true
}

func (o *Slot) HasStatus() bool {
	if o != nil && !IsNil(o.Status) {
		return true
	}

	return false
}

func (o *Slot) SetStatus(v string) {
	o.Status = &v
}

func (o *Slot) GetTenantId() string {
	if o == nil || IsNil(o.TenantId) {
		var ret string
		return ret
	}
	return *o.TenantId
}

func (o *Slot) GetTenantIdOk() (*string, bool) {
	if o == nil || IsNil(o.TenantId) {
		return nil, false
	}
	return o.TenantId, true
}

func (o *Slot) HasTenantId() bool {
	if o != nil && !IsNil(o.TenantId) {
		return true
	}

	return false
}

func (o *Slot) SetTenantId(v string) {
	o.TenantId = &v
}

func (o Slot) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o Slot) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.ChannelPrefix) {
		toSerialize["channelPrefix"] = o.ChannelPrefix
	}
	if !IsNil(o.Credentials) {
		toSerialize["credentials"] = o.Credentials
	}
	if !IsNil(o.Endpoint) {
		toSerialize["endpoint"] = o.Endpoint
	}
	if !IsNil(o.ExpiresAt) {
		toSerialize["expiresAt"] = o.ExpiresAt
	}
	if !IsNil(o.Instance) {
		toSerialize["instance"] = o.Instance
	}
	if !IsNil(o.ManagementUrl) {
		toSerialize["managementUrl"] = o.ManagementUrl
	}
	if !IsNil(o.Provider) {
		toSerialize["provider"] = o.Provider
	}
	if !IsNil(o.ResourceName) {
		toSerialize["resourceName"] = o.ResourceName
	}
	if !IsNil(o.Site) {
		toSerialize["site"] = o.Site
	}
	if !IsNil(o.SlotId) {
		toSerialize["slotId"] = o.SlotId
	}
	if !IsNil(o.Status) {
		toSerialize["status"] = o.Status
	}
	if !IsNil(o.TenantId) {
		toSerialize["tenantId"] = o.TenantId
	}
	return toSerialize, nil
}

type NullableSlot struct {
	value *Slot
	isSet bool
}

func (v NullableSlot) Get() *Slot {
	return v.value
}

func (v *NullableSlot) Set(val *Slot) {
	v.value = val
	v.isSet = true
}

func (v NullableSlot) IsSet() bool {
	return v.isSet
}

func (v *NullableSlot) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableSlot(val *Slot) *NullableSlot {
	return &NullableSlot{value: val, isSet: true}
}

func (v NullableSlot) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableSlot) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
