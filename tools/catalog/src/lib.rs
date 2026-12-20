//! Builds the Iz food catalog (`foods.json`, architecture/tracking.md section 1 "Yemek") from the hand-written
//! catalog source files and the downloaded FDC and CIQUAL data. The same input gives byte-identical output.

pub mod data;
pub mod build;
pub mod fold;

pub use build::{build, BuildError, CatalogSource};
pub use data::{CiqualFood, CiqualValue, Data, FdcFood, Portion};
