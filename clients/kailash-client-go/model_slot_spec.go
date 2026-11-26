package kailashclient

import (
	"encoding/json"
	"fmt"
	"gopkg.in/validator.v2"
)

type SlotSpec struct {
	ChromeSlotSpec      *ChromeSlotSpec
	DemoSlotSpec        *DemoSlotSpec
	EsSlotSpec          *EsSlotSpec
	HatchetSlotSpec     *HatchetSlotSpec
	MinioSlotSpec       *MinioSlotSpec
	MysqlSlotSpec       *MysqlSlotSpec
	PgSlotSpec          *PgSlotSpec
	RabbitmqSlotSpec    *RabbitmqSlotSpec
	RedisNsSlotSpec     *RedisNsSlotSpec
	RedisPinnedSlotSpec *RedisPinnedSlotSpec
	RedisSlotSpec       *RedisSlotSpec
}

func ChromeSlotSpecAsSlotSpec(v *ChromeSlotSpec) SlotSpec {
	return SlotSpec{
		ChromeSlotSpec: v,
	}
}

func DemoSlotSpecAsSlotSpec(v *DemoSlotSpec) SlotSpec {
	return SlotSpec{
		DemoSlotSpec: v,
	}
}

func EsSlotSpecAsSlotSpec(v *EsSlotSpec) SlotSpec {
	return SlotSpec{
		EsSlotSpec: v,
	}
}

func HatchetSlotSpecAsSlotSpec(v *HatchetSlotSpec) SlotSpec {
	return SlotSpec{
		HatchetSlotSpec: v,
	}
}

func MinioSlotSpecAsSlotSpec(v *MinioSlotSpec) SlotSpec {
	return SlotSpec{
		MinioSlotSpec: v,
	}
}

func MysqlSlotSpecAsSlotSpec(v *MysqlSlotSpec) SlotSpec {
	return SlotSpec{
		MysqlSlotSpec: v,
	}
}

func PgSlotSpecAsSlotSpec(v *PgSlotSpec) SlotSpec {
	return SlotSpec{
		PgSlotSpec: v,
	}
}

func RabbitmqSlotSpecAsSlotSpec(v *RabbitmqSlotSpec) SlotSpec {
	return SlotSpec{
		RabbitmqSlotSpec: v,
	}
}

func RedisNsSlotSpecAsSlotSpec(v *RedisNsSlotSpec) SlotSpec {
	return SlotSpec{
		RedisNsSlotSpec: v,
	}
}

func RedisPinnedSlotSpecAsSlotSpec(v *RedisPinnedSlotSpec) SlotSpec {
	return SlotSpec{
		RedisPinnedSlotSpec: v,
	}
}

func RedisSlotSpecAsSlotSpec(v *RedisSlotSpec) SlotSpec {
	return SlotSpec{
		RedisSlotSpec: v,
	}
}

func (dst *SlotSpec) UnmarshalJSON(data []byte) error {
	var err error
	match := 0

	err = newStrictDecoder(data).Decode(&dst.ChromeSlotSpec)
	if err == nil {
		jsonChromeSlotSpec, _ := json.Marshal(dst.ChromeSlotSpec)
		if string(jsonChromeSlotSpec) == "{}" {
			dst.ChromeSlotSpec = nil
		} else {
			if err = validator.Validate(dst.ChromeSlotSpec); err != nil {
				dst.ChromeSlotSpec = nil
			} else {
				match++
			}
		}
	} else {
		dst.ChromeSlotSpec = nil
	}

	err = newStrictDecoder(data).Decode(&dst.DemoSlotSpec)
	if err == nil {
		jsonDemoSlotSpec, _ := json.Marshal(dst.DemoSlotSpec)
		if string(jsonDemoSlotSpec) == "{}" {
			dst.DemoSlotSpec = nil
		} else {
			if err = validator.Validate(dst.DemoSlotSpec); err != nil {
				dst.DemoSlotSpec = nil
			} else {
				match++
			}
		}
	} else {
		dst.DemoSlotSpec = nil
	}

	err = newStrictDecoder(data).Decode(&dst.EsSlotSpec)
	if err == nil {
		jsonEsSlotSpec, _ := json.Marshal(dst.EsSlotSpec)
		if string(jsonEsSlotSpec) == "{}" {
			dst.EsSlotSpec = nil
		} else {
			if err = validator.Validate(dst.EsSlotSpec); err != nil {
				dst.EsSlotSpec = nil
			} else {
				match++
			}
		}
	} else {
		dst.EsSlotSpec = nil
	}

	err = newStrictDecoder(data).Decode(&dst.HatchetSlotSpec)
	if err == nil {
		jsonHatchetSlotSpec, _ := json.Marshal(dst.HatchetSlotSpec)
		if string(jsonHatchetSlotSpec) == "{}" {
			dst.HatchetSlotSpec = nil
		} else {
			if err = validator.Validate(dst.HatchetSlotSpec); err != nil {
				dst.HatchetSlotSpec = nil
			} else {
				match++
			}
		}
	} else {
		dst.HatchetSlotSpec = nil
	}

	err = newStrictDecoder(data).Decode(&dst.MinioSlotSpec)
	if err == nil {
		jsonMinioSlotSpec, _ := json.Marshal(dst.MinioSlotSpec)
		if string(jsonMinioSlotSpec) == "{}" {
			dst.MinioSlotSpec = nil
		} else {
			if err = validator.Validate(dst.MinioSlotSpec); err != nil {
				dst.MinioSlotSpec = nil
			} else {
				match++
			}
		}
	} else {
		dst.MinioSlotSpec = nil
	}

	err = newStrictDecoder(data).Decode(&dst.MysqlSlotSpec)
	if err == nil {
		jsonMysqlSlotSpec, _ := json.Marshal(dst.MysqlSlotSpec)
		if string(jsonMysqlSlotSpec) == "{}" {
			dst.MysqlSlotSpec = nil
		} else {
			if err = validator.Validate(dst.MysqlSlotSpec); err != nil {
				dst.MysqlSlotSpec = nil
			} else {
				match++
			}
		}
	} else {
		dst.MysqlSlotSpec = nil
	}

	err = newStrictDecoder(data).Decode(&dst.PgSlotSpec)
	if err == nil {
		jsonPgSlotSpec, _ := json.Marshal(dst.PgSlotSpec)
		if string(jsonPgSlotSpec) == "{}" {
			dst.PgSlotSpec = nil
		} else {
			if err = validator.Validate(dst.PgSlotSpec); err != nil {
				dst.PgSlotSpec = nil
			} else {
				match++
			}
		}
	} else {
		dst.PgSlotSpec = nil
	}

	err = newStrictDecoder(data).Decode(&dst.RabbitmqSlotSpec)
	if err == nil {
		jsonRabbitmqSlotSpec, _ := json.Marshal(dst.RabbitmqSlotSpec)
		if string(jsonRabbitmqSlotSpec) == "{}" {
			dst.RabbitmqSlotSpec = nil
		} else {
			if err = validator.Validate(dst.RabbitmqSlotSpec); err != nil {
				dst.RabbitmqSlotSpec = nil
			} else {
				match++
			}
		}
	} else {
		dst.RabbitmqSlotSpec = nil
	}

	err = newStrictDecoder(data).Decode(&dst.RedisNsSlotSpec)
	if err == nil {
		jsonRedisNsSlotSpec, _ := json.Marshal(dst.RedisNsSlotSpec)
		if string(jsonRedisNsSlotSpec) == "{}" {
			dst.RedisNsSlotSpec = nil
		} else {
			if err = validator.Validate(dst.RedisNsSlotSpec); err != nil {
				dst.RedisNsSlotSpec = nil
			} else {
				match++
			}
		}
	} else {
		dst.RedisNsSlotSpec = nil
	}

	err = newStrictDecoder(data).Decode(&dst.RedisPinnedSlotSpec)
	if err == nil {
		jsonRedisPinnedSlotSpec, _ := json.Marshal(dst.RedisPinnedSlotSpec)
		if string(jsonRedisPinnedSlotSpec) == "{}" {
			dst.RedisPinnedSlotSpec = nil
		} else {
			if err = validator.Validate(dst.RedisPinnedSlotSpec); err != nil {
				dst.RedisPinnedSlotSpec = nil
			} else {
				match++
			}
		}
	} else {
		dst.RedisPinnedSlotSpec = nil
	}

	err = newStrictDecoder(data).Decode(&dst.RedisSlotSpec)
	if err == nil {
		jsonRedisSlotSpec, _ := json.Marshal(dst.RedisSlotSpec)
		if string(jsonRedisSlotSpec) == "{}" {
			dst.RedisSlotSpec = nil
		} else {
			if err = validator.Validate(dst.RedisSlotSpec); err != nil {
				dst.RedisSlotSpec = nil
			} else {
				match++
			}
		}
	} else {
		dst.RedisSlotSpec = nil
	}

	if match > 1 {

		dst.ChromeSlotSpec = nil
		dst.DemoSlotSpec = nil
		dst.EsSlotSpec = nil
		dst.HatchetSlotSpec = nil
		dst.MinioSlotSpec = nil
		dst.MysqlSlotSpec = nil
		dst.PgSlotSpec = nil
		dst.RabbitmqSlotSpec = nil
		dst.RedisNsSlotSpec = nil
		dst.RedisPinnedSlotSpec = nil
		dst.RedisSlotSpec = nil

		return fmt.Errorf("data matches more than one schema in oneOf(SlotSpec)")
	} else if match == 1 {
		return nil
	} else {
		return fmt.Errorf("data failed to match schemas in oneOf(SlotSpec)")
	}
}

func (src SlotSpec) MarshalJSON() ([]byte, error) {
	if src.ChromeSlotSpec != nil {
		return json.Marshal(&src.ChromeSlotSpec)
	}

	if src.DemoSlotSpec != nil {
		return json.Marshal(&src.DemoSlotSpec)
	}

	if src.EsSlotSpec != nil {
		return json.Marshal(&src.EsSlotSpec)
	}

	if src.HatchetSlotSpec != nil {
		return json.Marshal(&src.HatchetSlotSpec)
	}

	if src.MinioSlotSpec != nil {
		return json.Marshal(&src.MinioSlotSpec)
	}

	if src.MysqlSlotSpec != nil {
		return json.Marshal(&src.MysqlSlotSpec)
	}

	if src.PgSlotSpec != nil {
		return json.Marshal(&src.PgSlotSpec)
	}

	if src.RabbitmqSlotSpec != nil {
		return json.Marshal(&src.RabbitmqSlotSpec)
	}

	if src.RedisNsSlotSpec != nil {
		return json.Marshal(&src.RedisNsSlotSpec)
	}

	if src.RedisPinnedSlotSpec != nil {
		return json.Marshal(&src.RedisPinnedSlotSpec)
	}

	if src.RedisSlotSpec != nil {
		return json.Marshal(&src.RedisSlotSpec)
	}

	return nil, nil
}

func (obj *SlotSpec) GetActualInstance() interface{} {
	if obj == nil {
		return nil
	}
	if obj.ChromeSlotSpec != nil {
		return obj.ChromeSlotSpec
	}

	if obj.DemoSlotSpec != nil {
		return obj.DemoSlotSpec
	}

	if obj.EsSlotSpec != nil {
		return obj.EsSlotSpec
	}

	if obj.HatchetSlotSpec != nil {
		return obj.HatchetSlotSpec
	}

	if obj.MinioSlotSpec != nil {
		return obj.MinioSlotSpec
	}

	if obj.MysqlSlotSpec != nil {
		return obj.MysqlSlotSpec
	}

	if obj.PgSlotSpec != nil {
		return obj.PgSlotSpec
	}

	if obj.RabbitmqSlotSpec != nil {
		return obj.RabbitmqSlotSpec
	}

	if obj.RedisNsSlotSpec != nil {
		return obj.RedisNsSlotSpec
	}

	if obj.RedisPinnedSlotSpec != nil {
		return obj.RedisPinnedSlotSpec
	}

	if obj.RedisSlotSpec != nil {
		return obj.RedisSlotSpec
	}

	return nil
}

func (obj SlotSpec) GetActualInstanceValue() interface{} {
	if obj.ChromeSlotSpec != nil {
		return *obj.ChromeSlotSpec
	}

	if obj.DemoSlotSpec != nil {
		return *obj.DemoSlotSpec
	}

	if obj.EsSlotSpec != nil {
		return *obj.EsSlotSpec
	}

	if obj.HatchetSlotSpec != nil {
		return *obj.HatchetSlotSpec
	}

	if obj.MinioSlotSpec != nil {
		return *obj.MinioSlotSpec
	}

	if obj.MysqlSlotSpec != nil {
		return *obj.MysqlSlotSpec
	}

	if obj.PgSlotSpec != nil {
		return *obj.PgSlotSpec
	}

	if obj.RabbitmqSlotSpec != nil {
		return *obj.RabbitmqSlotSpec
	}

	if obj.RedisNsSlotSpec != nil {
		return *obj.RedisNsSlotSpec
	}

	if obj.RedisPinnedSlotSpec != nil {
		return *obj.RedisPinnedSlotSpec
	}

	if obj.RedisSlotSpec != nil {
		return *obj.RedisSlotSpec
	}

	return nil
}

type NullableSlotSpec struct {
	value *SlotSpec
	isSet bool
}

func (v NullableSlotSpec) Get() *SlotSpec {
	return v.value
}

func (v *NullableSlotSpec) Set(val *SlotSpec) {
	v.value = val
	v.isSet = true
}

func (v NullableSlotSpec) IsSet() bool {
	return v.isSet
}

func (v *NullableSlotSpec) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableSlotSpec(val *SlotSpec) *NullableSlotSpec {
	return &NullableSlotSpec{value: val, isSet: true}
}

func (v NullableSlotSpec) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableSlotSpec) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
