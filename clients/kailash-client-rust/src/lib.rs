// Copyright (c) 2026 Yiting Qiang
// SPDX-License-Identifier: MIT

#![allow(unused_imports)]
#![allow(clippy::too_many_arguments)]

#[allow(clippy::needless_return, clippy::derivable_impls, clippy::empty_docs)]
pub mod apis;
#[allow(clippy::needless_return, clippy::derivable_impls, clippy::empty_docs)]
pub mod models;
pub mod errors;
pub mod wrapper;

pub use errors::KailashApiError;
pub use wrapper::KailashClient;
