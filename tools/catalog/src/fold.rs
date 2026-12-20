//! The search folding of architecture/tracking.md section 1 ("Arama", Katlama): Turkish lower case (I → ı,
//! İ → i), then ç→c, ğ→g, ı→i, ö→o, ş→s, ü→u, â→a, î→i, û→u, and runs of white space become one space.

pub fn fold(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    for ch in s.chars() {
        let lower: String = match ch {
            'I' => "ı".into(),
            'İ' => "i".into(),
            _ => ch.to_lowercase().collect(),
        };
        for c in lower.chars() {
            out.push(match c {
                'ç' => 'c',
                'ğ' => 'g',
                'ı' => 'i',
                'ö' => 'o',
                'ş' => 's',
                'ü' => 'u',
                'â' => 'a',
                'î' => 'i',
                'û' => 'u',
                // a combining dot above (a decomposed İ) is dropped
                '\u{0307}' => continue,
                _ => c,
            });
        }
    }
    out.split_whitespace().collect::<Vec<_>>().join(" ")
}
