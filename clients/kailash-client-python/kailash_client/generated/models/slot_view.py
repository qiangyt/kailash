from __future__ import annotations
import pprint
import re
import json

from datetime import datetime
from pydantic import BaseModel, ConfigDict, Field, StrictBool, StrictStr, field_validator
from typing import Any, ClassVar, Dict, List, Optional
from kailash_client.generated.models.slot_credentials import SlotCredentials
from typing import Optional, Set
from typing_extensions import Self
from pydantic_core import to_jsonable_python

class SlotView(BaseModel):

    caller_app: Optional[StrictStr] = Field(default=None, alias="callerApp")
    caller_run: Optional[StrictStr] = Field(default=None, alias="callerRun")
    category: Optional[StrictStr] = None
    channel_prefix: Optional[StrictStr] = Field(default=None, alias="channelPrefix")
    created_at: Optional[datetime] = Field(default=None, alias="createdAt")
    credentials: Optional[SlotCredentials] = None
    endpoint: Optional[StrictStr] = None
    expires_at: Optional[datetime] = Field(default=None, alias="expiresAt")
    management_url: Optional[StrictStr] = Field(default=None, alias="managementUrl")
    owner_nick_name: Optional[StrictStr] = Field(default=None, alias="ownerNickName")
    owner_username: Optional[StrictStr] = Field(default=None, alias="ownerUsername")
    provider: Optional[StrictBool] = None
    resource_name: Optional[StrictStr] = Field(default=None, alias="resourceName")
    site: Optional[StrictStr] = None
    slot_id: Optional[StrictStr] = Field(default=None, alias="slotId")
    status: Optional[StrictStr] = None
    tenant_id: Optional[StrictStr] = Field(default=None, alias="tenantId")
    __properties: ClassVar[List[str]] = ["callerApp", "callerRun", "category", "channelPrefix", "createdAt", "credentials", "endpoint", "expiresAt", "managementUrl", "ownerNickName", "ownerUsername", "provider", "resourceName", "site", "slotId", "status", "tenantId"]

    @field_validator('status')
    def status_validate_enum(cls, value):

        if value is None:
            return value

        if value not in set(['ALLOCATING', 'ALLOCATED', 'PROVISIONING', 'PROVISIONED', 'FAILED', 'RELEASING', 'SNAPSHOTTING', 'RESTORING']):
            raise ValueError("must be one of enum values ('ALLOCATING', 'ALLOCATED', 'PROVISIONING', 'PROVISIONED', 'FAILED', 'RELEASING', 'SNAPSHOTTING', 'RESTORING')")
        return value

    model_config = ConfigDict(
        validate_by_name=True,
        validate_by_alias=True,
        validate_assignment=True,
        protected_namespaces=(),
    )

    def to_str(self) -> str:

        return pprint.pformat(self.model_dump(by_alias=True))

    def to_json(self) -> str:

        return json.dumps(to_jsonable_python(self.to_dict()))

    @classmethod
    def from_json(cls, json_str: str) -> Optional[Self]:

        return cls.from_dict(json.loads(json_str))

    def to_dict(self) -> Dict[str, Any]:

        excluded_fields: Set[str] = set([
        ])

        _dict = self.model_dump(
            by_alias=True,
            exclude=excluded_fields,
            exclude_none=True,
        )

        if self.credentials:
            _dict['credentials'] = self.credentials.to_dict()
        return _dict

    @classmethod
    def from_dict(cls, obj: Optional[Dict[str, Any]]) -> Optional[Self]:

        if obj is None:
            return None

        if not isinstance(obj, dict):
            return cls.model_validate(obj)

        _obj = cls.model_validate({
            "callerApp": obj.get("callerApp"),
            "callerRun": obj.get("callerRun"),
            "category": obj.get("category"),
            "channelPrefix": obj.get("channelPrefix"),
            "createdAt": obj.get("createdAt"),
            "credentials": SlotCredentials.from_dict(obj["credentials"]) if obj.get("credentials") is not None else None,
            "endpoint": obj.get("endpoint"),
            "expiresAt": obj.get("expiresAt"),
            "managementUrl": obj.get("managementUrl"),
            "ownerNickName": obj.get("ownerNickName"),
            "ownerUsername": obj.get("ownerUsername"),
            "provider": obj.get("provider"),
            "resourceName": obj.get("resourceName"),
            "site": obj.get("site"),
            "slotId": obj.get("slotId"),
            "status": obj.get("status"),
            "tenantId": obj.get("tenantId")
        })
        return _obj
