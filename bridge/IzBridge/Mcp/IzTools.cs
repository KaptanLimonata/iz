using System.ComponentModel;
using System.Globalization;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Text.Encodings.Web;
using IzBridge.Core;
using IzBridge.Phone;
using ModelContextProtocol.Server;

namespace IzBridge.Mcp;

public sealed record MealItemArg(
    [property: Description("Hazır katalog anahtarı (find_foods'tan); kullanıcının yemeğinde boş")] string? FoodKey,
    [property: Description("Kullanıcının katalog satırının kimliği; hazır yemekte boş")] long? UserFoodId,
    [property: Description("Birim anahtarı, yemeğin birimlerinden biri (örnek: tabak)")] string Unit,
    [property: Description("Miktar, 0.25-20, 0.25'lik adım")] double Quantity,
    [property: Description("İsteğe bağlı gram (1-3000); verilmezse İz birimin gramından hesaplar")] double? Grams);

public sealed record FoodUnitArg(string Unit, double? Grams, double? KcalPerUnit, bool Default);

/// <summary>
/// The MCP tools of claude-bridge.md section 4. Dates are local "yyyy-MM-dd", times local "yyyy-MM-ddTHH:mm".
/// Grams and kcal of meal items are computed by İz, never taken from Claude. Mood and passive samples are not written.
/// Every write returns the operation's requestId (for undo_operation) and its result: applied, conflict, rejected or
/// queued (the phone is not connected; it is applied on the next connection).
/// </summary>
[McpServerToolType]
public sealed class IzTools(Bridge bridge)
{
    private static readonly JsonSerializerOptions Json = ProviderContract.Json;
    private BridgeConfig Cfg => bridge.Config;
    private DateTime Now => bridge.Clock.GetLocalNow().DateTime;

    private static long EpochDay(DateOnly d) => d.DayNumber - DateOnly.FromDateTime(DateTime.UnixEpoch).DayNumber;

    private static DateOnly ParseDay(string s) =>
        DateOnly.TryParseExact(s, "yyyy-MM-dd", CultureInfo.InvariantCulture, DateTimeStyles.None, out var d) ? d : throw new ArgumentException($"date {s} is not yyyy-MM-dd");

    private TimeZoneInfo Zone => bridge.Clock.LocalTimeZone;

    /// <summary>What every time-taking tool says about its times.</summary>
    private const string LocalTime = "Kullanıcının yerel saati, yyyy-MM-ddTHH:mm; okumaların verdiği farklı biçim de olur (örnek: 2026-12-18T01:10+03:00)";

    /// <summary>What every read says about its times and updatedAt.</summary>
    private const string ReadTimes = " Zamanlar kullanıcının yerel saatidir, farkıyla (örnek: 2026-12-18T01:10+03:00); günler yyyy-MM-dd; cevabın timeZone alanı saat dilimidir. updatedAt bir sürüm damgasıdır (düzeltme ve silmede geri verilir), zaman olarak okunmaz.";

    private DateTime ParseTime(string s) => LocalTimes.ParseInput(s, Zone);

    /// <summary>A read answer with its times local and its days as dates (<see cref="LocalTimes"/>).</summary>
    private string Shaped(JsonNode answer) => LocalTimes.Apply(answer, Zone).ToJsonString(Readable);

    /// <summary>Claude reads the answer as text: "+03:00" and Turkish letters as they are, not as \u002B or \u015F
    /// (the default encoder's HTML-safe escaping; the answer never goes into HTML).</summary>
    private static readonly JsonSerializerOptions Readable = new() { Encoder = JavaScriptEncoder.UnsafeRelaxedJsonEscaping };

    /// <summary>The day İz files a row under, as the phone's records() and day() do (BridgeApi.kt dayOfMinute, dayOfUtc);
    /// null for a row with no day.</summary>
    private static long? DayOf(string table, JsonObject r)
    {
        switch (table)
        {
            case "sessions": return (Num(r["startAt"]) ?? Num(r["endAt"])) is { } m ? OfMinute(m) : null;
            case "instant_entries": return Num(r["at"]) is { } a ? OfMinute(a) : null;
            case "passive_samples" or "place_stays":
                return Num(r["startUtc"]) is { } ms ? FloorDiv(ms + (Num(r["zoneOffsetMin"]) ?? 0) * MsPerMinute, MsPerDay) : null;
            case "passive_overrides": return Num(r["epochDay"]) ?? (Num(r["startAt"]) is { } o ? OfMinute(o) : null);
            default: return Num(r["epochDay"]);
        }
    }

    private static long? Num(JsonNode? n) => n is JsonValue v && v.TryGetValue<long>(out var x) ? x : n is JsonValue d && d.TryGetValue<double>(out var y) ? (long)y : null;

    private const long MinutesPerDay = 1440;
    private const long MsPerMinute = 60_000;
    private const long MsPerDay = 86_400_000;

    private static long FloorDiv(long a, long b) => Math.DivRem(a, b) is var (q, r) && r < 0 ? q - 1 : q;

    /// <summary>The epoch day of a naive local minute (floor, as BridgeApi.kt dayOfMinute).</summary>
    private static long OfMinute(long m) => FloorDiv(m, MinutesPerDay);

    /// <summary>A session that reaches into day <paramref name="d"/>, as the phone's day() takes it (start before the
    /// day's end, end from its start on).</summary>
    private static bool Overlaps(JsonObject r, long d)
    {
        if ((Num(r["startAt"]) ?? Num(r["endAt"])) is not { } a) return false;
        var b = Num(r["endAt"]) ?? a;
        return a < (d + 1) * MinutesPerDay && b >= d * MinutesPerDay;
    }

    /// <summary>The copy's rows that <paramref name="keepRow"/> takes, with the meal items of its sessions after them,
    /// in the phone's form.</summary>
    private static JsonObject CopyRecords(JsonNode snap, Func<string, JsonObject, bool> keepRow)
    {
        var rows = SnapshotRows(snap, (table, r) => table != "meal_items" && keepRow(table, r)).ToList();
        var sessions = rows.Where(r => r!["table"]!.GetValue<string>() == "sessions").Select(r => r!["id"]!.GetValue<long>()).ToHashSet();
        var items = ((snap["tables"] as JsonObject)?["meal_items"] as JsonArray ?? []).OfType<JsonObject>()
            .Where(m => m["sessionId"] is JsonValue v && v.TryGetValue<long>(out var id) && sessions.Contains(id))
            .Select(m => { var c = (JsonObject)m.DeepClone(); c["table"] = "meal_items"; return (JsonNode?)c; });
        var ordered = rows.Where(r => r!["table"]!.GetValue<string>() == "sessions").Concat(items).Concat(rows.Where(r => r!["table"]!.GetValue<string>() != "sessions"));
        return new JsonObject { ["records"] = new JsonArray(ordered.ToArray()) };
    }

    private static string Time(DateTime t) => t.ToString("yyyy-MM-dd'T'HH:mm", CultureInfo.InvariantCulture);

    private static string Error(string message) => new JsonObject { ["result"] = "rejected", ["message"] = message }.ToJsonString();

    private string Write(string tool, WriteRequest r)
    {
        var res = bridge.Submit(r);
        bridge.Store.Access($"tool {tool} {r.Op} {r.Table} {res.RowId} {res.Result}");
        return JsonSerializer.Serialize(res, Json);
    }

    private string Guard(Func<string> body)
    {
        try { return body(); }
        catch (ArgumentException e) { return Error(e.Message); }
    }

    private IReadOnlyList<TrackerInfo> Trackers()
    {
        var node = bridge.Read(ProviderContract.Trackers, VisibleTrackers)["data"];
        var arr = node is JsonObject o ? o["trackers"] : node;
        return arr?.AsArray().Select(t => new TrackerInfo(
            t!["id"]!.GetValue<long>(), t["name"]?.GetValue<string>() ?? "", t["type"]?.GetValue<string>() ?? "",
            t["builtinKey"]?.GetValue<string>(), t["unit"]?.GetValue<string>())).ToList() ?? [];
    }

    private TrackerInfo Tracker(long id) => Trackers().FirstOrDefault(t => t.Id == id) ?? throw new ArgumentException($"tracker {id} does not exist");

    private JsonArray CatalogFoods()
    {
        var node = bridge.ReadCatalog()["data"];
        return (node is JsonObject o ? o["foods"] : node) as JsonArray ?? [];
    }

    private IReadOnlyList<CatalogFood> Catalog() => CatalogFoods().Select(f => new CatalogFood(
        f!["key"]?.GetValue<string>(), f["userFoodId"]?.GetValue<long>(),
        f["units"]?.AsArray().Select(u => u!["unit"]!.GetValue<string>()).ToList() ?? [])).ToList();

    /// <summary>The copy's fields without the retired ones (<see cref="Validator.RetiredKeys"/>), as İz's own answer has them.</summary>
    private static JsonNode VisibleTrackers(JsonNode snap) => new JsonArray((snap["trackers"] as JsonArray ?? []).OfType<JsonObject>()
        .Where(t => t["builtinKey"]?.GetValue<string>() is not { } k || !Validator.RetiredKeys.Contains(k)).Select(t => (JsonNode?)t.DeepClone()).ToArray());

    /// <summary>The copy's rows that <paramref name="keep"/> takes; a retired field's rows never (tracking.md section 1,
    /// "Kaldırılan hazır alan").</summary>
    private static IEnumerable<JsonNode?> SnapshotRows(JsonNode snap, Func<string, JsonObject, bool> keep)
    {
        var retired = (snap["trackers"] as JsonArray ?? []).OfType<JsonObject>()
            .Where(t => t["builtinKey"]?.GetValue<string>() is { } k && Validator.RetiredKeys.Contains(k)).Select(t => t["id"]!.GetValue<long>()).ToHashSet();
        return (snap["tables"] as JsonObject ?? [])
            .SelectMany(t => (t.Value as JsonArray ?? []).OfType<JsonObject>()
                .Where(r => !(r["trackerId"]?.GetValue<long>() is { } id && retired.Contains(id)) && keep(t.Key, r))
                .Select(r => { var c = (JsonObject)r.DeepClone(); c["table"] = t.Key; return (JsonNode?)c; }));
    }

    // ------------------------------------------------------------------ reads

    [McpServerTool(Name = "list_trackers", ReadOnly = true), Description("İz'deki alanlar: kimlik, ad, tür, builtinKey, birim.")]
    public string ListTrackers() => Shaped(bridge.Read(ProviderContract.Trackers, VisibleTrackers));

    [McpServerTool(Name = "get_records", ReadOnly = true), Description("Bir alanın iki gün arasındaki kayıtları, ekleyenleriyle (en çok maxRangeDays gün)." + ReadTimes)]
    public string GetRecords(long trackerId, [Description("yyyy-MM-dd")] string from, [Description("yyyy-MM-dd")] string to) => Guard(() =>
    {
        var (f, t) = (ParseDay(from), ParseDay(to));
        if (Validator.Range(f, t, Cfg) is { } e) return Error(e);
        Tracker(trackerId);
        var (fd, td) = (EpochDay(f), EpochDay(t));
        // from the copy as the phone answers: the asked days only (DayOf), meal items with their sessions
        return Shaped(bridge.Read(ProviderContract.Records(trackerId, fd, td), s => CopyRecords(s, (table, r) =>
            r["trackerId"]?.GetValue<long>() == trackerId && DayOf(table, r) is { } d && d >= fd && d <= td)));
    });

    [McpServerTool(Name = "get_day", ReadOnly = true), Description("Bir günün özeti: uyanık gün aralığı (awakeFrom, awakeTo; kalkıştan sonraki ilk yatışa kadar, kalkış yoksa null), uyku, ruh hali ritmi, oturumlar, yemek kalemleri ve toplam kalori, su, kilo, ekran süresi, adım; relations: günün dört ilişki satırı (günü açan gece: durum, yatış, uykuya dalış, saatin uyku süresi, uykuya dalma süresi, gece hareketi; sabah rengi ve ritim renkleri yalnız renk olarak; adım, ilçe ve il süreleri, yolda süre; yattıktan sonra ekranda ve ekran kapandıktan uykuya dalana kadar geçen dakika). Ruh hali sayı olarak verilmez." + ReadTimes)]
    public string GetDay([Description("yyyy-MM-dd")] string day) => Guard(() =>
    {
        var d = EpochDay(ParseDay(day));
        return Shaped(bridge.ReadDay(d, s => new JsonObject
        {
            ["note"] = "özet telefonda hesaplanır; bu gün son eşitlemede yok, burada kopyadaki o güne ait kayıtlar var",
            // the day's rows as the phone's day() takes them: a session that reaches into the day, the rest by DayOf
            ["records"] = CopyRecords(s, (table, r) => table == "sessions" ? Overlaps(r, d) : DayOf(table, r) == d)["records"]!.DeepClone(),
        }));
    });

    [McpServerTool(Name = "get_profile", ReadOnly = true), Description("Doğum tarihi (yyyy-MM-dd) ve boy (updatedAt ile, sürüm damgası).")]
    public string GetProfile() => Shaped(bridge.Read(ProviderContract.Profile, s => s["profile"]));

    [McpServerTool(Name = "get_status", ReadOnly = true), Description("Durum: genel hâl, boyutlar, ölçülerin s, r, M, S değerleri, neden anahtarı, hesap anı (İz hesaplar)." + ReadTimes)]
    public string GetStatus([Description("yyyy-MM-dd; boşsa bugün")] string? day = null) => Guard(() =>
    {
        var d = day == null ? DateOnly.FromDateTime(Now) : ParseDay(day);
        var answer = bridge.Read(ProviderContract.Status(EpochDay(d)), s => s["status"]);
        // the computer's tailnet name changed since phone pair (claude-bridge.md section 7, "Hedef adı")
        if (bridge.PhoneNotice is { } notice) answer["phoneNotice"] = notice;
        return Shaped(answer);
    });

    [McpServerTool(Name = "find_foods", ReadOnly = true), Description("Yemek kataloğunda arama (Türkçe katlama, ad ve eşanlam) ya da kategori; birimler ve gramlarıyla.")]
    public string FindFoods([Description("Arama metni")] string? query = null, [Description("Kategori anahtarı")] string? category = null)
    {
        var q = query == null ? null : Fold(query).Split(' ', StringSplitOptions.RemoveEmptyEntries);
        var hits = CatalogFoods().OfType<JsonObject>().Where(f =>
        {
            if (category != null && f["category"]?.GetValue<string>() != category) return false;
            if (q == null) return true;
            var words = new[] { f["name"]?.GetValue<string>() ?? "" }.Concat(f["aliases"]?.AsArray().Select(a => a!.GetValue<string>()) ?? [])
                .SelectMany(n => Fold(n).Split(' ')).ToList();
            return q.All(w => words.Any(x => x.StartsWith(w, StringComparison.Ordinal)));
        }).Take(Cfg.MaxFoodResults).Select(f => (JsonNode)f.DeepClone()).ToArray();
        return new JsonObject { ["foods"] = new JsonArray(hits) }.ToJsonString();
    }

    /// <summary>tracking.md section 1 "Katlama".</summary>
    public static string Fold(string s)
    {
        var sb = new StringBuilder();
        foreach (var ch in s)
        {
            var lower = ch switch { 'I' => "ı", 'İ' => "i", _ => char.ToLowerInvariant(ch).ToString() };
            foreach (var c in lower)
                sb.Append(c switch { 'ç' => 'c', 'ğ' => 'g', 'ı' => 'i', 'ö' => 'o', 'ş' => 's', 'ü' => 'u', 'â' => 'a', 'î' => 'i', 'û' => 'u', _ => c });
        }
        return string.Join(' ', sb.ToString().Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries));
    }

    // ------------------------------------------------------------------ writes

    [McpServerTool(Name = "add_session"), Description("Oturum ekler (uyku, yemek, okuma...). Yemekte kalemler: gram ve kalori İz'de katalogdan hesaplanır.")]
    public string AddSession(long trackerId, [Description(LocalTime)] string start, [Description(LocalTime)] string end,
        string? note = null, MealItemArg[]? items = null) => Guard(() =>
    {
        var tracker = Tracker(trackerId);
        var (s, e) = (ParseTime(start), ParseTime(end));
        var list = (items ?? []).Select(i => new MealItemInput(i.FoodKey, i.UserFoodId, i.Unit, i.Quantity, i.Grams)).ToList();
        if (Validator.Session(tracker, s, e, Now, note, list, list.Count > 0 ? Catalog() : [], Cfg) is { } err) return Error(err);
        var values = new JsonObject { ["trackerId"] = trackerId, ["startAt"] = Time(s), ["endAt"] = Time(e), ["note"] = note ?? "", ["source"] = "manual", ["addedBy"] = "claude" };
        JsonObject? children = list.Count == 0 ? null : new JsonObject
        {
            ["meal_items"] = new JsonArray(list.Select((i, n) => (JsonNode)new JsonObject
                { ["position"] = n, ["foodKey"] = i.FoodKey, ["userFoodId"] = i.UserFoodId, ["unit"] = i.Unit, ["quantity"] = i.Quantity, ["grams"] = i.Grams, ["addedBy"] = "claude" }).ToArray()),
        };
        return Write("add_session", new WriteRequest(Bridge.NewRequestId(), "insert", "sessions", null, null, values, children));
    });

    [McpServerTool(Name = "add_instant"), Description("Anlık kayıt ekler (su ml 1-3000, kilo kg 20-300).")]
    public string AddInstant(long trackerId, [Description(LocalTime)] string at, double value, string? note = null) => Guard(() =>
    {
        var t = ParseTime(at);
        if (t > Now) return Error("time is in the future");
        if (Validator.Instant(Tracker(trackerId), value, note, Cfg) is { } err) return Error(err);
        return Write("add_instant", new WriteRequest(Bridge.NewRequestId(), "insert", "instant_entries", null, null,
            new JsonObject { ["trackerId"] = trackerId, ["at"] = Time(t), ["value"] = value, ["note"] = note ?? "", ["addedBy"] = "claude" }));
    });

    [McpServerTool(Name = "set_day_value"), Description("Genel bir alana gün değeri yazar; kullanıcının o günkü kaydının üstüne yazmaz (çakışma döner).")]
    public string SetDayValue(long trackerId, [Description("yyyy-MM-dd")] string day, double? value = null, string[]? choices = null, string? note = null) => Guard(() =>
    {
        var tracker = Tracker(trackerId);
        if (tracker.Type is not ("NUMBER" or "DURATION" or "BOOLEAN" or "RATING" or "CHOICE")) return Error($"tracker {trackerId} is not a general day tracker");
        if (value == null && (choices == null || choices.Length == 0)) return Error("give a value or choices");
        if (Validator.Note(note, Cfg) is { } err) return Error(err);
        return Write("set_day_value", new WriteRequest(Bridge.NewRequestId(), "insert", "day_entries", null, null, new JsonObject
        {
            ["trackerId"] = trackerId, ["epochDay"] = EpochDay(ParseDay(day)), ["value"] = value,
            ["choices"] = choices == null ? null : new JsonArray(choices.Select(c => (JsonNode)c).ToArray()), ["note"] = note ?? "", ["addedBy"] = "claude",
        }));
    });

    [McpServerTool(Name = "add_location_day"), Description("Bir güne yer adları yazar; kullanıcının o günkü kaydının üstüne yazmaz.")]
    public string AddLocationDay([Description("yyyy-MM-dd")] string day, string[] places) => Guard(() =>
    {
        if (places.Length == 0 || places.Any(p => string.IsNullOrWhiteSpace(p) || p.Length > 100)) return Error("each place name must be 1-100 characters");
        var tracker = Trackers().FirstOrDefault(t => t.BuiltinKey == "location") ?? throw new ArgumentException("no location tracker");
        return Write("add_location_day", new WriteRequest(Bridge.NewRequestId(), "insert", "location_days", null, null, new JsonObject
            { ["trackerId"] = tracker.Id, ["epochDay"] = EpochDay(ParseDay(day)), ["places"] = new JsonArray(places.Select(p => (JsonNode)p).ToArray()), ["addedBy"] = "claude" }));
    });

    [McpServerTool(Name = "correct_passive"), Description("Kendiliğinden toplanan bir veriyi düzeltir (steps, screen_on, notifications, watch_sleep); kaynağın değeri değişmez. Var olan düzeltmeyi değiştirirken overrideId ve updatedAt verilir.")]
    public string CorrectPassive(long trackerId, string kind, [Description("yyyy-MM-dd; günlük toplamlarda")] string? day = null,
        [Description("saat uykusu kaydının kimliği")] string? externalId = null, double? value = null,
        [Description("saat uykusunda; " + LocalTime)] string? start = null, [Description("saat uykusunda; " + LocalTime)] string? end = null, bool hide = false,
        long? overrideId = null, long? updatedAt = null, string? note = null) => Guard(() =>
    {
        var (s, e) = (start == null ? (DateTime?)null : ParseTime(start), end == null ? (DateTime?)null : ParseTime(end));
        if (Validator.Passive(kind, value, s, e, hide, Cfg) is { } err) return Error(err);
        if ((kind is "steps" or "screen_on" or "notifications") ? day == null : externalId == null) return Error("daily totals need day; watch_sleep needs externalId");
        if (Validator.Note(note, Cfg) is { } n) return Error(n);
        Tracker(trackerId);
        var values = new JsonObject
        {
            ["trackerId"] = trackerId, ["kind"] = kind, ["epochDay"] = day == null ? null : EpochDay(ParseDay(day)), ["externalId"] = externalId,
            ["value"] = value, ["startAt"] = s == null ? null : Time(s.Value), ["endAt"] = e == null ? null : Time(e.Value), ["hidden"] = hide, ["note"] = note ?? "", ["addedBy"] = "claude",
        };
        return overrideId == null
            ? Write("correct_passive", new WriteRequest(Bridge.NewRequestId(), "insert", "passive_overrides", null, null, values))
            : Write("correct_passive", new WriteRequest(Bridge.NewRequestId(), "update", "passive_overrides", overrideId, updatedAt ?? throw new ArgumentException("updatedAt is needed"), values));
    });

    [McpServerTool(Name = "revert_passive"), Description("Bir düzeltmeyi siler; kaynağın değeri yeniden geçerli olur.")]
    public string RevertPassive(long overrideId, long updatedAt) =>
        Write("revert_passive", new WriteRequest(Bridge.NewRequestId(), "delete", "passive_overrides", overrideId, updatedAt, null));

    [McpServerTool(Name = "save_food"), Description("Kataloğa yemek ekler ya da hazır bir yemeği düzenler (baseKey); kullanıcının satırını değiştirirken userFoodId ve updatedAt verilir.")]
    public string SaveFood(string name, string category, FoodUnitArg[] units, double? kcalPer100g = null, string? baseKey = null,
        string[]? aliases = null, bool hidden = false, long? userFoodId = null, long? updatedAt = null) => Guard(() =>
    {
        if (Validator.Food(name, category, kcalPer100g, units.Select(u => (u.Unit, u.Grams, u.KcalPerUnit, u.Default)).ToList()) is { } err) return Error(err);
        var values = new JsonObject
        {
            ["baseKey"] = baseKey, ["hidden"] = hidden, ["name"] = name, ["category"] = category, ["kcalPer100g"] = kcalPer100g,
            ["aliases"] = string.Join(",", aliases ?? []), ["unitsJson"] = JsonSerializer.Serialize(units, Json), ["addedBy"] = "claude",
        };
        return userFoodId == null
            ? Write("save_food", new WriteRequest(Bridge.NewRequestId(), "insert", "user_foods", null, null, values))
            : Write("save_food", new WriteRequest(Bridge.NewRequestId(), "update", "user_foods", userFoodId, updatedAt ?? throw new ArgumentException("updatedAt is needed"), values));
    });

    [McpServerTool(Name = "revert_food"), Description("Hazır bir yemeğin düzenleme satırını siler; yemek katalogdaki hâline döner.")]
    public string RevertFood(long userFoodId, long updatedAt) =>
        Write("revert_food", new WriteRequest(Bridge.NewRequestId(), "delete", "user_foods", userFoodId, updatedAt, null));

    [McpServerTool(Name = "set_profile"), Description("Doğum tarihi (yyyy-MM-dd) ve boy (cm); okunan updatedAt ile.")]
    public string SetProfile(long updatedAt, string? birthDate = null, double? heightCm = null) => Guard(() =>
    {
        var b = birthDate == null ? (DateOnly?)null : ParseDay(birthDate);
        if (Validator.Profile(b, heightCm, DateOnly.FromDateTime(Now)) is { } err) return Error(err);
        var values = new JsonObject();
        if (b != null) values["birthDate"] = EpochDay(b.Value);
        if (heightCm != null) values["heightCm"] = heightCm;
        return Write("set_profile", new WriteRequest(Bridge.NewRequestId(), "update", "profile", 1, updatedAt, values));
    });

    [McpServerTool(Name = "edit_record"), Description("Bir kaydı düzeltir (kullanıcınınkiler dahil); önce işlem yedeği alınır, okunan updatedAt (sürüm damgası) tutmazsa çakışma döner.")]
    public string EditRecord(string table, long id, [Description("okunan sürüm damgası")] long updatedAt,
        [Description("Değişecek alanlar (JSON nesnesi); startAt, endAt, at: " + LocalTime + "; epochDay: yyyy-MM-dd")] JsonObject values) => Guard(() =>
    {
        ProviderContract.CheckTable(table);
        if (table == "profile") return Error("use set_profile");
        var v = (JsonObject)values.DeepClone();
        foreach (var k in new[] { "id", "updatedAt", "addedBy", "trackerId", "sessionId" }) v.Remove(k);
        if (v.Count == 0) return Error("nothing to change");
        if (v["note"]?.GetValue<string>() is { } note && Validator.Note(note, Cfg) is { } err) return Error(err);
        // what the reads give goes back in İz's own forms
        foreach (var k in v.Select(p => p.Key).ToList())
        {
            if (v[k] is not JsonValue val || !val.TryGetValue<string>(out var text)) continue;
            if (k is "startAt" or "endAt" or "at") v[k] = Time(ParseTime(text));
            else if (k is "epochDay") v[k] = EpochDay(ParseDay(text));
            else if (k.EndsWith("Utc", StringComparison.Ordinal))
                v[k] = DateTimeOffset.TryParse(text, CultureInfo.InvariantCulture, DateTimeStyles.None, out var at) ? at.ToUnixTimeMilliseconds() : throw new ArgumentException($"{k}: time {text} has no offset");
        }
        v["addedBy"] = "claude";
        return Write("edit_record", new WriteRequest(Bridge.NewRequestId(), "update", table, id, updatedAt, v));
    });

    [McpServerTool(Name = "delete_record"), Description("Bir kaydı siler (kullanıcınınkiler dahil); önce işlem yedeği alınır, undo_operation ile geri gelir.")]
    public string DeleteRecord(string table, long id, long updatedAt) => Guard(() =>
    {
        ProviderContract.CheckTable(table);
        if (table == "profile") return Error("the profile is not deleted");
        return Write("delete_record", new WriteRequest(Bridge.NewRequestId(), "delete", table, id, updatedAt, null));
    });

    [McpServerTool(Name = "undo_operation"), Description("Köprünün bir işlemini işlem yedeğinden geri alır; geri alma da yedeklenir.")]
    public string UndoOperation(string requestId) => Guard(() =>
    {
        ProviderContract.CheckRequestId(requestId);
        var res = bridge.Undo(requestId);
        bridge.Store.Access($"tool undo_operation {res.RowId} {res.Result}");
        return JsonSerializer.Serialize(res, Json);
    });
}
