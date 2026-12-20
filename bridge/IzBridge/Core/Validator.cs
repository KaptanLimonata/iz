namespace IzBridge.Core;

public sealed record TrackerInfo(long Id, string Name, string Type, string? BuiltinKey, string? Unit);

/// <summary>A catalog food as the bridge needs it for validation: key (ready catalog) or user food id, and its units.</summary>
public sealed record CatalogFood(string? Key, long? UserFoodId, IReadOnlyList<string> Units);

public sealed record MealItemInput(string? FoodKey, long? UserFoodId, string Unit, double Quantity, double? Grams);

/// <summary>
/// The server side of the write rules (claude-bridge.md section 4 "Doğrulama"; İz applies them again in the
/// provider). Every method returns null when valid, otherwise the reason. Ranges: tracking.md section 1.
/// </summary>
public static class Validator
{
    /// <summary>Ready fields the user retired (tracking.md section 1, "Kaldırılan hazır alan"; İz's <c>Builtins.RETIRED</c>): reads from
    /// the copy leave them and their rows out, the way İz's own answers do.</summary>
    public static readonly IReadOnlySet<string> RetiredKeys = new HashSet<string> { "heart_rate" };

    private static bool Step(double v, double step) => Math.Abs(v / step - Math.Round(v / step)) < 1e-9;

    public static string? Note(string? note, BridgeConfig cfg) =>
        note != null && note.Length > cfg.NoteMaxChars ? $"note longer than {cfg.NoteMaxChars} characters" : null;

    /// <summary>add_session: a session-type tracker; start &lt; end ≤ now; duration ≤ openLimitHours; note length; meal items.</summary>
    public static string? Session(TrackerInfo tracker, DateTime start, DateTime end, DateTime now, string? note,
        IReadOnlyList<MealItemInput> items, IReadOnlyList<CatalogFood> catalog, BridgeConfig cfg)
    {
        if (tracker.Type is not ("SESSION" or "SLEEP")) return $"tracker {tracker.Id} is not a session tracker";
        if (!(start < end)) return "start must be before end";
        if (end > now) return "end is in the future";
        var limit = cfg.OpenLimitHours(tracker.BuiltinKey);
        if (end - start > TimeSpan.FromHours(limit)) return $"longer than {limit} hours";
        if (Note(note, cfg) is { } n) return n;
        if (items.Count > 0 && tracker.BuiltinKey != "meal") return "meal items belong to the meal tracker";
        foreach (var item in items)
            if (MealItem(item, catalog) is { } e) return e;
        return null;
    }

    /// <summary>A meal item: the food exists, the unit is one of its units, quantity 0.25-20 in steps of 0.25, grams 1-3000.</summary>
    public static string? MealItem(MealItemInput item, IReadOnlyList<CatalogFood> catalog)
    {
        if ((item.FoodKey == null) == (item.UserFoodId == null)) return "a meal item names exactly one of foodKey, userFoodId";
        var food = catalog.FirstOrDefault(f => item.FoodKey != null ? f.Key == item.FoodKey : f.UserFoodId == item.UserFoodId);
        if (food == null) return $"food {item.FoodKey ?? item.UserFoodId?.ToString()} is not in the catalog";
        if (!food.Units.Contains(item.Unit)) return $"unit {item.Unit} is not a unit of this food";
        if (item.Quantity < 0.25 || item.Quantity > 20 || !Step(item.Quantity, 0.25)) return "quantity must be 0.25-20 in steps of 0.25";
        if (item.Grams is { } g && (g < 1 || g > 3000)) return "grams must be 1-3000";
        return null;
    }

    /// <summary>add_instant: an instant-type tracker; water 1-3000 ml, weight 20-300 kg (step 0.1).</summary>
    public static string? Instant(TrackerInfo tracker, double value, string? note, BridgeConfig cfg)
    {
        if (tracker.Type != "INSTANT") return $"tracker {tracker.Id} is not an instant tracker";
        if (tracker.BuiltinKey == "water" && (value < 1 || value > 3000)) return "water must be 1-3000 ml";
        if (tracker.BuiltinKey == "weight" && (value < 20 || value > 300 || !Step(value, 0.1))) return "weight must be 20-300 kg in steps of 0.1";
        return Note(note, cfg);
    }

    /// <summary>set_profile: birth date 1900-01-01..today, height 50-250 cm in steps of 0.5; at least one value.</summary>
    public static string? Profile(DateOnly? birthDate, double? heightCm, DateOnly today)
    {
        if (birthDate == null && heightCm == null) return "give a birth date, a height or both";
        if (birthDate is { } b && (b < new DateOnly(1900, 1, 1) || b > today)) return "birth date must be 1900-01-01..today";
        if (heightCm is { } h && (h < 50 || h > 250 || !Step(h, 0.5))) return "height must be 50-250 cm in steps of 0.5";
        return null;
    }

    /// <summary>correct_passive: steps 0-100000, screen_on 0-1440, notifications 0-10000, watch_sleep start &lt; end and ≤ openLimitHours.sleep.
    /// Heart rate is not in İz: it is not corrected.</summary>
    public static string? Passive(string kind, double? value, DateTime? start, DateTime? end, bool hide, BridgeConfig cfg)
    {
        if (kind is not ("steps" or "screen_on" or "notifications" or "watch_sleep")) return $"{kind} cannot be corrected";
        (double Min, double Max)? range = kind switch
        {
            "steps" => (0, 100000),
            "screen_on" => (0, 1440),
            "notifications" => (0, 10000),
            _ => null,
        };
        if (hide) return kind is "watch_sleep" ? null : $"{kind} totals cannot be hidden";
        if (range is { } r)
            return value is { } v && v >= r.Min && v <= r.Max ? null : $"{kind} must be {r.Min}-{r.Max}";
        if (start is not { } s || end is not { } e || !(s < e)) return "watch_sleep needs start before end";
        var limit = cfg.OpenLimitHours("sleep");
        return e - s > TimeSpan.FromHours(limit) ? $"longer than {limit} hours" : null;
    }

    /// <summary>get_records: from ≤ to and at most maxRangeDays days.</summary>
    public static string? Range(DateOnly from, DateOnly to, BridgeConfig cfg)
    {
        if (from > to) return "from must not be after to";
        return to.DayNumber - from.DayNumber + 1 > cfg.MaxRangeDays ? $"at most {cfg.MaxRangeDays} days" : null;
    }

    /// <summary>save_food: name, category, kcal/100 g 0-900 or per-unit kcal 0-5000, unit grams 1-2000, one default unit.</summary>
    public static string? Food(string name, string category, double? kcalPer100g, IReadOnlyList<(string Unit, double? Grams, double? KcalPerUnit, bool Default)> units)
    {
        if (string.IsNullOrWhiteSpace(name)) return "empty name";
        if (string.IsNullOrWhiteSpace(category)) return "empty category";
        if (kcalPer100g is { } k && (k < 0 || k > 900)) return "kcal/100 g must be 0-900";
        if (units.Count == 0) return "no units";
        if (units.Count(u => u.Default) != 1) return "exactly one default unit";
        foreach (var u in units)
        {
            if (string.IsNullOrWhiteSpace(u.Unit)) return "empty unit";
            if (u.Grams is { } g && (g < 1 || g > 2000)) return $"unit {u.Unit}: grams must be 1-2000";
            if (u.KcalPerUnit is { } c && (c < 0 || c > 5000)) return $"unit {u.Unit}: kcal per unit must be 0-5000";
            if (kcalPer100g == null && u.KcalPerUnit == null) return $"unit {u.Unit}: needs kcal per unit when the food has no kcal/100 g";
        }
        return null;
    }
}
