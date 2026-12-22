//! Reads sketches from stdin, one after the other, and prints which variables ezpz finds under-constrained.
//!
//! A sketch is a line `sketch`, one line `var <start value>` per variable (numbered from 0), constraint lines and `end`:
//!
//! ```text
//! fix v value            equal v w               dx x0 y0 x1 y1 value    (x1 - x0 = value)
//! dy x0 y0 x1 y1 value   length x0 y0 x1 y1 v    mid x0 y0 x1 y1 xm ym   (length: distance of the points = variable v)
//! ```
//!
//! The answer is one line per sketch: `free` and the numbers of the under-constrained variables, or `failed` and the reason.
use std::io::{self, BufRead, Write};

use ezpz::datatypes::inputs::{DatumDistance, DatumLineSegment, DatumPoint};
use ezpz::{Config, Constraint, ConstraintRequest, Id, solve_analysis};

fn constraint(words: &[&str]) -> Constraint {
    let id = |i: usize| -> Id { words[i].parse().expect("variable number") };
    let value = |i: usize| -> f64 { words[i].parse().expect("value") };
    let point = |i: usize| DatumPoint::new_xy(id(i), id(i + 1));
    match words[0] {
        "fix" => Constraint::Fixed(id(1), value(2)),
        "equal" => Constraint::ScalarEqual(id(1), id(2)),
        // ezpz measures from the second point to the first
        "dx" => Constraint::HorizontalDistance(point(3), point(1), value(5)),
        "dy" => Constraint::VerticalDistance(point(3), point(1), value(5)),
        "length" => Constraint::DistanceVar(point(1), point(3), DatumDistance::new(id(5))),
        "mid" => Constraint::Midpoint(DatumLineSegment::new(point(1), point(3)), point(5)),
        other => panic!("unknown line: {other}"),
    }
}

fn solve(vars: &[f64], constraints: &[ConstraintRequest]) -> String {
    let start = vars.iter().enumerate().map(|(i, v)| (i as Id, *v)).collect();
    match solve_analysis(constraints, start, Config::default()) {
        Err(e) => format!("failed {}", e.error),
        Ok(s) if !s.outcome.converged() || s.outcome.is_unsatisfied() => {
            format!("failed unsatisfied: {:?}", s.outcome.unsatisfied())
        }
        Ok(s) => {
            let free: Vec<String> = s.analysis.underconstrained().iter().map(Id::to_string).collect();
            format!("free {}", free.join(" "))
        }
    }
}

fn main() {
    let mut out = io::stdout().lock();
    let (mut vars, mut constraints) = (Vec::new(), Vec::new());
    for line in io::stdin().lock().lines() {
        let line = line.expect("stdin");
        let words: Vec<&str> = line.split_whitespace().collect();
        match words[0] {
            "sketch" => {
                vars.clear();
                constraints.clear();
            }
            "var" => vars.push(words[1].parse().expect("start value")),
            "end" => writeln!(out, "{}", solve(&vars, &constraints)).expect("stdout"),
            _ => constraints.push(ConstraintRequest::highest_priority(constraint(&words))),
        }
    }
}
