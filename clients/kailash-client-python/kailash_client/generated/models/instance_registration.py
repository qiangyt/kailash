from __future__ import annotations
import pprint
import re
import json

from pydantic import BaseModel, ConfigDict, Field, StrictStr
from typing import Any, ClassVar, Dict, List, Optional
from typing_extensions import Annotated
from kailash_client.generated.models.slot_credentials import SlotCredentials
from typing import Optional, Set
from typing_extensions import Self
from pydantic_core import to_jsonable_python

class InstanceRegistration(BaseModel):

    admin_credentials: Optional[SlotCredentials] = Field(default=None, alias="adminCredentials")
    attributes: Optional[Dict[str, StrictStr]] = None
    capacity: Annotated[int, Field(strict=True, ge=1)]
    endpoint: Annotated[str, Field(min_length=1, strict=True)]
    management_url: Optional[StrictStr] = Field(default=None, alias="managementUrl")
    version: Optional[StrictStr] = None
    __properties: ClassVar[List[str]] = ["adminCredentials", "attributes", "capacity", "endpoint", "managementUrl", "version"]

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

        if self.admin_credentials:
            _dict['adminCredentials'] = self.admin_credentials.to_dict()
        return _dict

    @classmethod
    def from_dict(cls, obj: Optional[Dict[str, Any]]) -> Optional[Self]:

        if obj is None:
            return None

        if not isinstance(obj, dict):
            return cls.model_validate(obj)

        _obj = cls.model_validate({
            "adminCredentials": SlotCredentials.from_dict(obj["adminCredentials"]) if obj.get("adminCredentials") is not None else None,
            "attributes": obj.get("attributes"),
            "capacity": obj.get("capacity"),
            "endpoint": obj.get("endpoint"),
            "managementUrl": obj.get("managementUrl"),
            "version": obj.get("version")
        })
        return _obj
