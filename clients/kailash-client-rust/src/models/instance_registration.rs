use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct InstanceRegistration {
    #[serde(rename = "adminCredentials", skip_serializing_if = "Option::is_none")]
    pub admin_credentials: Option<Box<models::SlotCredentials>>,
    #[serde(rename = "attributes", skip_serializing_if = "Option::is_none")]
    pub attributes: Option<std::collections::HashMap<String, String>>,
    #[serde(rename = "capacity")]
    pub capacity: i32,
    #[serde(rename = "endpoint")]
    pub endpoint: String,
    #[serde(rename = "managementUrl", skip_serializing_if = "Option::is_none")]
    pub management_url: Option<String>,
    #[serde(rename = "version", skip_serializing_if = "Option::is_none")]
    pub version: Option<String>,
}

impl InstanceRegistration {
    pub fn new(capacity: i32, endpoint: String) -> InstanceRegistration {
        InstanceRegistration {
            admin_credentials: None,
            attributes: None,
            capacity,
            endpoint,
            management_url: None,
            version: None,
        }
    }
}
