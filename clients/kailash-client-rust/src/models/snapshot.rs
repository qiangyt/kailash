use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct Snapshot {
    #[serde(rename = "autoDeleteOnRelease", skip_serializing_if = "Option::is_none")]
    pub auto_delete_on_release: Option<bool>,
    #[serde(rename = "createdAt", skip_serializing_if = "Option::is_none")]
    pub created_at: Option<chrono::DateTime<chrono::FixedOffset>>,
    #[serde(rename = "slotId", skip_serializing_if = "Option::is_none")]
    pub slot_id: Option<String>,
    #[serde(rename = "snapshotId", skip_serializing_if = "Option::is_none")]
    pub snapshot_id: Option<String>,
}

impl Snapshot {
    pub fn new() -> Snapshot {
        Snapshot {
            auto_delete_on_release: None,
            created_at: None,
            slot_id: None,
            snapshot_id: None,
        }
    }
}
