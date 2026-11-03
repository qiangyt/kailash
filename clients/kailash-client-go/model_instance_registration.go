package kailashclient

import (
	"bytes"
	"encoding/json"
	"fmt"
)

var _ MappedNullable = &InstanceRegistration{}

type InstanceRegistration struct {
	AdminCredentials *SlotCredentials  `json:"adminCredentials,omitempty"`
	Attributes       map[string]string `json:"attributes,omitempty"`
	Capacity         int32             `json:"capacity"`
	Endpoint         string            `json:"endpoint"`
	ManagementUrl    *string           `json:"managementUrl,omitempty"`
	Version          *string           `json:"version,omitempty"`
}

type _InstanceRegistration InstanceRegistration

func NewInstanceRegistration(capacity int32, endpoint string) *InstanceRegistration {
	this := InstanceRegistration{}
	this.Capacity = capacity
	this.Endpoint = endpoint
	return &this
}

func NewInstanceRegistrationWithDefaults() *InstanceRegistration {
	this := InstanceRegistration{}
	return &this
}

func (o *InstanceRegistration) GetAdminCredentials() SlotCredentials {
	if o == nil || IsNil(o.AdminCredentials) {
		var ret SlotCredentials
		return ret
	}
	return *o.AdminCredentials
}

func (o *InstanceRegistration) GetAdminCredentialsOk() (*SlotCredentials, bool) {
	if o == nil || IsNil(o.AdminCredentials) {
		return nil, false
	}
	return o.AdminCredentials, true
}

func (o *InstanceRegistration) HasAdminCredentials() bool {
	if o != nil && !IsNil(o.AdminCredentials) {
		return true
	}

	return false
}

func (o *InstanceRegistration) SetAdminCredentials(v SlotCredentials) {
	o.AdminCredentials = &v
}

func (o *InstanceRegistration) GetAttributes() map[string]string {
	if o == nil || IsNil(o.Attributes) {
		var ret map[string]string
		return ret
	}
	return o.Attributes
}

func (o *InstanceRegistration) GetAttributesOk() (map[string]string, bool) {
	if o == nil || IsNil(o.Attributes) {
		return map[string]string{}, false
	}
	return o.Attributes, true
}

func (o *InstanceRegistration) HasAttributes() bool {
	if o != nil && !IsNil(o.Attributes) {
		return true
	}

	return false
}

func (o *InstanceRegistration) SetAttributes(v map[string]string) {
	o.Attributes = v
}

func (o *InstanceRegistration) GetCapacity() int32 {
	if o == nil {
		var ret int32
		return ret
	}

	return o.Capacity
}

func (o *InstanceRegistration) GetCapacityOk() (*int32, bool) {
	if o == nil {
		return nil, false
	}
	return &o.Capacity, true
}

func (o *InstanceRegistration) SetCapacity(v int32) {
	o.Capacity = v
}

func (o *InstanceRegistration) GetEndpoint() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.Endpoint
}

func (o *InstanceRegistration) GetEndpointOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.Endpoint, true
}

func (o *InstanceRegistration) SetEndpoint(v string) {
	o.Endpoint = v
}

func (o *InstanceRegistration) GetManagementUrl() string {
	if o == nil || IsNil(o.ManagementUrl) {
		var ret string
		return ret
	}
	return *o.ManagementUrl
}

func (o *InstanceRegistration) GetManagementUrlOk() (*string, bool) {
	if o == nil || IsNil(o.ManagementUrl) {
		return nil, false
	}
	return o.ManagementUrl, true
}

func (o *InstanceRegistration) HasManagementUrl() bool {
	if o != nil && !IsNil(o.ManagementUrl) {
		return true
	}

	return false
}

func (o *InstanceRegistration) SetManagementUrl(v string) {
	o.ManagementUrl = &v
}

func (o *InstanceRegistration) GetVersion() string {
	if o == nil || IsNil(o.Version) {
		var ret string
		return ret
	}
	return *o.Version
}

func (o *InstanceRegistration) GetVersionOk() (*string, bool) {
	if o == nil || IsNil(o.Version) {
		return nil, false
	}
	return o.Version, true
}

func (o *InstanceRegistration) HasVersion() bool {
	if o != nil && !IsNil(o.Version) {
		return true
	}

	return false
}

func (o *InstanceRegistration) SetVersion(v string) {
	o.Version = &v
}

func (o InstanceRegistration) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o InstanceRegistration) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.AdminCredentials) {
		toSerialize["adminCredentials"] = o.AdminCredentials
	}
	if !IsNil(o.Attributes) {
		toSerialize["attributes"] = o.Attributes
	}
	toSerialize["capacity"] = o.Capacity
	toSerialize["endpoint"] = o.Endpoint
	if !IsNil(o.ManagementUrl) {
		toSerialize["managementUrl"] = o.ManagementUrl
	}
	if !IsNil(o.Version) {
		toSerialize["version"] = o.Version
	}
	return toSerialize, nil
}

func (o *InstanceRegistration) UnmarshalJSON(data []byte) (err error) {

	requiredProperties := []string{
		"capacity",
		"endpoint",
	}

	allProperties := make(map[string]interface{})

	err = json.Unmarshal(data, &allProperties)

	if err != nil {
		return err
	}

	for _, requiredProperty := range requiredProperties {
		if _, exists := allProperties[requiredProperty]; !exists {
			return fmt.Errorf("no value given for required property %v", requiredProperty)
		}
	}

	varInstanceRegistration := _InstanceRegistration{}

	decoder := json.NewDecoder(bytes.NewReader(data))
	decoder.DisallowUnknownFields()
	err = decoder.Decode(&varInstanceRegistration)

	if err != nil {
		return err
	}

	*o = InstanceRegistration(varInstanceRegistration)

	return err
}

type NullableInstanceRegistration struct {
	value *InstanceRegistration
	isSet bool
}

func (v NullableInstanceRegistration) Get() *InstanceRegistration {
	return v.value
}

func (v *NullableInstanceRegistration) Set(val *InstanceRegistration) {
	v.value = val
	v.isSet = true
}

func (v NullableInstanceRegistration) IsSet() bool {
	return v.isSet
}

func (v *NullableInstanceRegistration) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableInstanceRegistration(val *InstanceRegistration) *NullableInstanceRegistration {
	return &NullableInstanceRegistration{value: val, isSet: true}
}

func (v NullableInstanceRegistration) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableInstanceRegistration) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
