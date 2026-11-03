use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct Slot {
    #[serde(rename = "category", skip_serializing_if = "Option::is_none")]
    pub category: Option<String>,
    #[serde(rename = "channelPrefix", skip_serializing_if = "Option::is_none")]
    pub channel_prefix: Option<String>,
    #[serde(rename = "credentials", skip_serializing_if = "Option::is_none")]
    pub credentials: Option<Box<models::SlotCredentials>>,
    #[serde(rename = "endpoint", skip_serializing_if = "Option::is_none")]
    pub endpoint: Option<String>,
    #[serde(rename = "expiresAt", skip_serializing_if = "Option::is_none")]
    pub expires_at: Option<chrono::DateTime<chrono::FixedOffset>>,
    #[serde(rename = "instance", skip_serializing_if = "Option::is_none")]
    pub instance: Option<Box<models::InstanceDescriptor>>,
    #[serde(rename = "managementUrl", skip_serializing_if = "Option::is_none")]
    pub management_url: Option<String>,
    #[serde(rename = "provider", skip_serializing_if = "Option::is_none")]
    pub provider: Option<bool>,
    #[serde(rename = "resourceName", skip_serializing_if = "Option::is_none")]
    pub resource_name: Option<String>,
    #[serde(rename = "site", skip_serializing_if = "Option::is_none")]
    pub site: Option<String>,
    #[serde(rename = "slotId", skip_serializing_if = "Option::is_none")]
    pub slot_id: Option<String>,
    #[serde(rename = "status", skip_serializing_if = "Option::is_none")]
    pub status: Option<Status>,
    #[serde(rename = "tenantId", skip_serializing_if = "Option::is_none")]
    pub tenant_id: Option<String>,
}

impl Slot {
    pub fn new() -> Slot {
        Slot {
            category: None,
            channel_prefix: None,
            credentials: None,
            endpoint: None,
            expires_at: None,
            instance: None,
            management_url: None,
            provider: None,
            resource_name: None,
            site: None,
            slot_id: None,
            status: None,
            tenant_id: None,
        }
    }
}
#[derive(Clone, Copy, Debug, Eq, PartialEq, Ord, PartialOrd, Hash, Serialize, Deserialize)]
pub enum Status {
    #[serde(rename = "ALLOCATING")]
    Allocating,
    #[serde(rename = "ALLOCATED")]
    Allocated,
    #[serde(rename = "PROVISIONING")]
    Provisioning,
    #[serde(rename = "PROVISIONED")]
    Provisioned,
    #[serde(rename = "FAILED")]
    Failed,
    #[serde(rename = "RELEASING")]
    Releasing,
    #[serde(rename = "SNAPSHOTTING")]
    Snapshotting,
    #[serde(rename = "RESTORING")]
    Restoring,
}

impl Default for Status {
    fn default() -> Status {
        Self::Allocating
    }
}
