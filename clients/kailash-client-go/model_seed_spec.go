package kailashclient

import (
	"encoding/json"
	"fmt"
	"gopkg.in/validator.v2"
)

type SeedSpec struct {
	DemoSeedSpec        *DemoSeedSpec
	EsSeedSpec          *EsSeedSpec
	MinioSeedSpec       *MinioSeedSpec
	MysqlSeedSpec       *MysqlSeedSpec
	PgSeedSpec          *PgSeedSpec
	RabbitmqSeedSpec    *RabbitmqSeedSpec
	RedisNsSeedSpec     *RedisNsSeedSpec
	RedisPinnedSeedSpec *RedisPinnedSeedSpec
	RedisSeedSpec       *RedisSeedSpec
}

func DemoSeedSpecAsSeedSpec(v *DemoSeedSpec) SeedSpec {
	return SeedSpec{
		DemoSeedSpec: v,
	}
}

func EsSeedSpecAsSeedSpec(v *EsSeedSpec) SeedSpec {
	return SeedSpec{
		EsSeedSpec: v,
	}
}

func MinioSeedSpecAsSeedSpec(v *MinioSeedSpec) SeedSpec {
	return SeedSpec{
		MinioSeedSpec: v,
	}
}

func MysqlSeedSpecAsSeedSpec(v *MysqlSeedSpec) SeedSpec {
	return SeedSpec{
		MysqlSeedSpec: v,
	}
}

func PgSeedSpecAsSeedSpec(v *PgSeedSpec) SeedSpec {
	return SeedSpec{
		PgSeedSpec: v,
	}
}

func RabbitmqSeedSpecAsSeedSpec(v *RabbitmqSeedSpec) SeedSpec {
	return SeedSpec{
		RabbitmqSeedSpec: v,
	}
}

func RedisNsSeedSpecAsSeedSpec(v *RedisNsSeedSpec) SeedSpec {
	return SeedSpec{
		RedisNsSeedSpec: v,
	}
}

func RedisPinnedSeedSpecAsSeedSpec(v *RedisPinnedSeedSpec) SeedSpec {
	return SeedSpec{
		RedisPinnedSeedSpec: v,
	}
}

func RedisSeedSpecAsSeedSpec(v *RedisSeedSpec) SeedSpec {
	return SeedSpec{
		RedisSeedSpec: v,
	}
}

func (dst *SeedSpec) UnmarshalJSON(data []byte) error {
	var err error
	match := 0

	err = newStrictDecoder(data).Decode(&dst.DemoSeedSpec)
	if err == nil {
		jsonDemoSeedSpec, _ := json.Marshal(dst.DemoSeedSpec)
		if string(jsonDemoSeedSpec) == "{}" {
			dst.DemoSeedSpec = nil
		} else {
			if err = validator.Validate(dst.DemoSeedSpec); err != nil {
				dst.DemoSeedSpec = nil
			} else {
				match++
			}
		}
	} else {
		dst.DemoSeedSpec = nil
	}

	err = newStrictDecoder(data).Decode(&dst.EsSeedSpec)
	if err == nil {
		jsonEsSeedSpec, _ := json.Marshal(dst.EsSeedSpec)
		if string(jsonEsSeedSpec) == "{}" {
			dst.EsSeedSpec = nil
		} else {
			if err = validator.Validate(dst.EsSeedSpec); err != nil {
				dst.EsSeedSpec = nil
			} else {
				match++
			}
		}
	} else {
		dst.EsSeedSpec = nil
	}

	err = newStrictDecoder(data).Decode(&dst.MinioSeedSpec)
	if err == nil {
		jsonMinioSeedSpec, _ := json.Marshal(dst.MinioSeedSpec)
		if string(jsonMinioSeedSpec) == "{}" {
			dst.MinioSeedSpec = nil
		} else {
			if err = validator.Validate(dst.MinioSeedSpec); err != nil {
				dst.MinioSeedSpec = nil
			} else {
				match++
			}
		}
	} else {
		dst.MinioSeedSpec = nil
	}

	err = newStrictDecoder(data).Decode(&dst.MysqlSeedSpec)
	if err == nil {
		jsonMysqlSeedSpec, _ := json.Marshal(dst.MysqlSeedSpec)
		if string(jsonMysqlSeedSpec) == "{}" {
			dst.MysqlSeedSpec = nil
		} else {
			if err = validator.Validate(dst.MysqlSeedSpec); err != nil {
				dst.MysqlSeedSpec = nil
			} else {
				match++
			}
		}
	} else {
		dst.MysqlSeedSpec = nil
	}

	err = newStrictDecoder(data).Decode(&dst.PgSeedSpec)
	if err == nil {
		jsonPgSeedSpec, _ := json.Marshal(dst.PgSeedSpec)
		if string(jsonPgSeedSpec) == "{}" {
			dst.PgSeedSpec = nil
		} else {
			if err = validator.Validate(dst.PgSeedSpec); err != nil {
				dst.PgSeedSpec = nil
			} else {
				match++
			}
		}
	} else {
		dst.PgSeedSpec = nil
	}

	err = newStrictDecoder(data).Decode(&dst.RabbitmqSeedSpec)
	if err == nil {
		jsonRabbitmqSeedSpec, _ := json.Marshal(dst.RabbitmqSeedSpec)
		if string(jsonRabbitmqSeedSpec) == "{}" {
			dst.RabbitmqSeedSpec = nil
		} else {
			if err = validator.Validate(dst.RabbitmqSeedSpec); err != nil {
				dst.RabbitmqSeedSpec = nil
			} else {
				match++
			}
		}
	} else {
		dst.RabbitmqSeedSpec = nil
	}

	err = newStrictDecoder(data).Decode(&dst.RedisNsSeedSpec)
	if err == nil {
		jsonRedisNsSeedSpec, _ := json.Marshal(dst.RedisNsSeedSpec)
		if string(jsonRedisNsSeedSpec) == "{}" {
			dst.RedisNsSeedSpec = nil
		} else {
			if err = validator.Validate(dst.RedisNsSeedSpec); err != nil {
				dst.RedisNsSeedSpec = nil
			} else {
				match++
			}
		}
	} else {
		dst.RedisNsSeedSpec = nil
	}

	err = newStrictDecoder(data).Decode(&dst.RedisPinnedSeedSpec)
	if err == nil {
		jsonRedisPinnedSeedSpec, _ := json.Marshal(dst.RedisPinnedSeedSpec)
		if string(jsonRedisPinnedSeedSpec) == "{}" {
			dst.RedisPinnedSeedSpec = nil
		} else {
			if err = validator.Validate(dst.RedisPinnedSeedSpec); err != nil {
				dst.RedisPinnedSeedSpec = nil
			} else {
				match++
			}
		}
	} else {
		dst.RedisPinnedSeedSpec = nil
	}

	err = newStrictDecoder(data).Decode(&dst.RedisSeedSpec)
	if err == nil {
		jsonRedisSeedSpec, _ := json.Marshal(dst.RedisSeedSpec)
		if string(jsonRedisSeedSpec) == "{}" {
			dst.RedisSeedSpec = nil
		} else {
			if err = validator.Validate(dst.RedisSeedSpec); err != nil {
				dst.RedisSeedSpec = nil
			} else {
				match++
			}
		}
	} else {
		dst.RedisSeedSpec = nil
	}

	if match > 1 {

		dst.DemoSeedSpec = nil
		dst.EsSeedSpec = nil
		dst.MinioSeedSpec = nil
		dst.MysqlSeedSpec = nil
		dst.PgSeedSpec = nil
		dst.RabbitmqSeedSpec = nil
		dst.RedisNsSeedSpec = nil
		dst.RedisPinnedSeedSpec = nil
		dst.RedisSeedSpec = nil

		return fmt.Errorf("data matches more than one schema in oneOf(SeedSpec)")
	} else if match == 1 {
		return nil
	} else {
		return fmt.Errorf("data failed to match schemas in oneOf(SeedSpec)")
	}
}

func (src SeedSpec) MarshalJSON() ([]byte, error) {
	if src.DemoSeedSpec != nil {
		return json.Marshal(&src.DemoSeedSpec)
	}

	if src.EsSeedSpec != nil {
		return json.Marshal(&src.EsSeedSpec)
	}

	if src.MinioSeedSpec != nil {
		return json.Marshal(&src.MinioSeedSpec)
	}

	if src.MysqlSeedSpec != nil {
		return json.Marshal(&src.MysqlSeedSpec)
	}

	if src.PgSeedSpec != nil {
		return json.Marshal(&src.PgSeedSpec)
	}

	if src.RabbitmqSeedSpec != nil {
		return json.Marshal(&src.RabbitmqSeedSpec)
	}

	if src.RedisNsSeedSpec != nil {
		return json.Marshal(&src.RedisNsSeedSpec)
	}

	if src.RedisPinnedSeedSpec != nil {
		return json.Marshal(&src.RedisPinnedSeedSpec)
	}

	if src.RedisSeedSpec != nil {
		return json.Marshal(&src.RedisSeedSpec)
	}

	return nil, nil
}

func (obj *SeedSpec) GetActualInstance() interface{} {
	if obj == nil {
		return nil
	}
	if obj.DemoSeedSpec != nil {
		return obj.DemoSeedSpec
	}

	if obj.EsSeedSpec != nil {
		return obj.EsSeedSpec
	}

	if obj.MinioSeedSpec != nil {
		return obj.MinioSeedSpec
	}

	if obj.MysqlSeedSpec != nil {
		return obj.MysqlSeedSpec
	}

	if obj.PgSeedSpec != nil {
		return obj.PgSeedSpec
	}

	if obj.RabbitmqSeedSpec != nil {
		return obj.RabbitmqSeedSpec
	}

	if obj.RedisNsSeedSpec != nil {
		return obj.RedisNsSeedSpec
	}

	if obj.RedisPinnedSeedSpec != nil {
		return obj.RedisPinnedSeedSpec
	}

	if obj.RedisSeedSpec != nil {
		return obj.RedisSeedSpec
	}

	return nil
}

func (obj SeedSpec) GetActualInstanceValue() interface{} {
	if obj.DemoSeedSpec != nil {
		return *obj.DemoSeedSpec
	}

	if obj.EsSeedSpec != nil {
		return *obj.EsSeedSpec
	}

	if obj.MinioSeedSpec != nil {
		return *obj.MinioSeedSpec
	}

	if obj.MysqlSeedSpec != nil {
		return *obj.MysqlSeedSpec
	}

	if obj.PgSeedSpec != nil {
		return *obj.PgSeedSpec
	}

	if obj.RabbitmqSeedSpec != nil {
		return *obj.RabbitmqSeedSpec
	}

	if obj.RedisNsSeedSpec != nil {
		return *obj.RedisNsSeedSpec
	}

	if obj.RedisPinnedSeedSpec != nil {
		return *obj.RedisPinnedSeedSpec
	}

	if obj.RedisSeedSpec != nil {
		return *obj.RedisSeedSpec
	}

	return nil
}

type NullableSeedSpec struct {
	value *SeedSpec
	isSet bool
}

func (v NullableSeedSpec) Get() *SeedSpec {
	return v.value
}

func (v *NullableSeedSpec) Set(val *SeedSpec) {
	v.value = val
	v.isSet = true
}

func (v NullableSeedSpec) IsSet() bool {
	return v.isSet
}

func (v *NullableSeedSpec) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableSeedSpec(val *SeedSpec) *NullableSeedSpec {
	return &NullableSeedSpec{value: val, isSet: true}
}

func (v NullableSeedSpec) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableSeedSpec) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
