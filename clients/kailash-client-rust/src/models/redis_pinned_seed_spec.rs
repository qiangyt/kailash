use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct RedisPinnedSeedSpec {
    #[serde(rename = "category", skip_serializing_if = "Option::is_none")]
    pub category: Option<String>,
    #[serde(rename = "empty", skip_serializing_if = "Option::is_none")]
    pub empty: Option<bool>,
        #[serde(rename = "entries", skip_serializing_if = "Option::is_none")]
    pub entries: Option<Vec<models::SeedEntry>>,
}

impl RedisPinnedSeedSpec {
    pub fn new() -> RedisPinnedSeedSpec {
        RedisPinnedSeedSpec {
            category: None,
            empty: None,
            entries: None,
        }
    }
}
