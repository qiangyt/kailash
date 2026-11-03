package kailashclient

import (
	"encoding/json"
	"time"
)

var _ MappedNullable = &Snapshot{}

type Snapshot struct {
	AutoDeleteOnRelease *bool      `json:"autoDeleteOnRelease,omitempty"`
	CreatedAt           *time.Time `json:"createdAt,omitempty"`
	SlotId              *string    `json:"slotId,omitempty"`
	SnapshotId          *string    `json:"snapshotId,omitempty"`
}

func NewSnapshot() *Snapshot {
	this := Snapshot{}
	return &this
}

func NewSnapshotWithDefaults() *Snapshot {
	this := Snapshot{}
	return &this
}

func (o *Snapshot) GetAutoDeleteOnRelease() bool {
	if o == nil || IsNil(o.AutoDeleteOnRelease) {
		var ret bool
		return ret
	}
	return *o.AutoDeleteOnRelease
}

func (o *Snapshot) GetAutoDeleteOnReleaseOk() (*bool, bool) {
	if o == nil || IsNil(o.AutoDeleteOnRelease) {
		return nil, false
	}
	return o.AutoDeleteOnRelease, true
}

func (o *Snapshot) HasAutoDeleteOnRelease() bool {
	if o != nil && !IsNil(o.AutoDeleteOnRelease) {
		return true
	}

	return false
}

func (o *Snapshot) SetAutoDeleteOnRelease(v bool) {
	o.AutoDeleteOnRelease = &v
}

func (o *Snapshot) GetCreatedAt() time.Time {
	if o == nil || IsNil(o.CreatedAt) {
		var ret time.Time
		return ret
	}
	return *o.CreatedAt
}

func (o *Snapshot) GetCreatedAtOk() (*time.Time, bool) {
	if o == nil || IsNil(o.CreatedAt) {
		return nil, false
	}
	return o.CreatedAt, true
}

func (o *Snapshot) HasCreatedAt() bool {
	if o != nil && !IsNil(o.CreatedAt) {
		return true
	}

	return false
}

func (o *Snapshot) SetCreatedAt(v time.Time) {
	o.CreatedAt = &v
}

func (o *Snapshot) GetSlotId() string {
	if o == nil || IsNil(o.SlotId) {
		var ret string
		return ret
	}
	return *o.SlotId
}

func (o *Snapshot) GetSlotIdOk() (*string, bool) {
	if o == nil || IsNil(o.SlotId) {
		return nil, false
	}
	return o.SlotId, true
}

func (o *Snapshot) HasSlotId() bool {
	if o != nil && !IsNil(o.SlotId) {
		return true
	}

	return false
}

func (o *Snapshot) SetSlotId(v string) {
	o.SlotId = &v
}

func (o *Snapshot) GetSnapshotId() string {
	if o == nil || IsNil(o.SnapshotId) {
		var ret string
		return ret
	}
	return *o.SnapshotId
}

func (o *Snapshot) GetSnapshotIdOk() (*string, bool) {
	if o == nil || IsNil(o.SnapshotId) {
		return nil, false
	}
	return o.SnapshotId, true
}

func (o *Snapshot) HasSnapshotId() bool {
	if o != nil && !IsNil(o.SnapshotId) {
		return true
	}

	return false
}

func (o *Snapshot) SetSnapshotId(v string) {
	o.SnapshotId = &v
}

func (o Snapshot) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o Snapshot) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.AutoDeleteOnRelease) {
		toSerialize["autoDeleteOnRelease"] = o.AutoDeleteOnRelease
	}
	if !IsNil(o.CreatedAt) {
		toSerialize["createdAt"] = o.CreatedAt
	}
	if !IsNil(o.SlotId) {
		toSerialize["slotId"] = o.SlotId
	}
	if !IsNil(o.SnapshotId) {
		toSerialize["snapshotId"] = o.SnapshotId
	}
	return toSerialize, nil
}

type NullableSnapshot struct {
	value *Snapshot
	isSet bool
}

func (v NullableSnapshot) Get() *Snapshot {
	return v.value
}

func (v *NullableSnapshot) Set(val *Snapshot) {
	v.value = val
	v.isSet = true
}

func (v NullableSnapshot) IsSet() bool {
	return v.isSet
}

func (v *NullableSnapshot) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableSnapshot(val *Snapshot) *NullableSnapshot {
	return &NullableSnapshot{value: val, isSet: true}
}

func (v NullableSnapshot) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableSnapshot) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
