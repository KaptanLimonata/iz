using System.Globalization;
using System.Text.Json.Nodes;
using System.Text.RegularExpressions;

namespace IzBridge.Core;

/// <summary>
/// Every time in a read answer as the user's local time with its offset, every day as yyyy-MM-dd. İz keeps session,
/// mood and instant times as naive local epoch minutes (TimeUtil.kt) and passive and place times as UTC ms with the
/// offset of that moment; raw, the minutes are easily taken for UTC and shifted by the zone's offset. Naive minutes
/// take the offset of this computer's zone at that wall time (İz stores none); a UTC time takes its row's
/// zoneOffsetMin when it has one (a field's createdAt is UTC ms too). updatedAt is a version stamp and stays as it is.
/// Applied at the tool boundary, so answers from the phone, from the last sync and from the copy look the same.
/// </summary>
public static partial class LocalTimes
{
    private static readonly HashSet<string> MinuteKeys = ["startAt", "endAt", "at"];
    private static readonly HashSet<string> DayKeys = ["epochDay", "day", "birthDate"];
    private static readonly HashSet<string> InstantKeys = ["snapshotAt", "computedAt"];

    [GeneratedRegex(@"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$")]
    private static partial Regex NaiveText();

    public static JsonNode Apply(JsonNode answer, TimeZoneInfo zone)
    {
        Walk(answer, zone);
        if (answer is JsonObject root) root["timeZone"] = $"{ZoneName(zone)} ({Offset(zone.GetUtcOffset(DateTime.UtcNow))})";
        return answer;
    }

    /// <summary>A naive local time as İz's minutes (the wall clock counted as if UTC).</summary>
    public static DateTime FromMinutes(long minutes) => DateTime.UnixEpoch.AddMinutes(minutes);

    private static string Day(long epochDay) => DateOnly.FromDayNumber(DateOnly.FromDateTime(DateTime.UnixEpoch).DayNumber + (int)epochDay).ToString("yyyy-MM-dd", CultureInfo.InvariantCulture);

    private static void Walk(JsonNode? node, TimeZoneInfo zone)
    {
        switch (node)
        {
            case JsonArray a:
                foreach (var item in a) Walk(item, zone);
                break;
            case JsonObject o:
                foreach (var key in o.Select(p => p.Key).ToList())
                {
                    var v = o[key];
                    if (v is JsonObject or JsonArray) { Walk(v, zone); continue; }
                    if (v is not JsonValue value || key == "updatedAt") continue;
                    if (value.TryGetValue<long>(out var n) || (value.TryGetValue<double>(out var dbl) && dbl % 1 == 0 && (n = (long)dbl) == dbl))
                    {
                        if (MinuteKeys.Contains(key)) o[key] = Local(FromMinutes(n), zone);
                        else if (key.EndsWith("Utc", StringComparison.Ordinal) || key == "createdAt") o[key] = FromUtc(n, o["zoneOffsetMin"], zone);
                        else if (DayKeys.Contains(key)) o[key] = Day(n);
                    }
                    else if (value.TryGetValue<string>(out var s))
                    {
                        if (NaiveText().IsMatch(s) && DateTime.TryParseExact(s, "yyyy-MM-dd'T'HH:mm", CultureInfo.InvariantCulture, DateTimeStyles.None, out var t)) o[key] = Local(t, zone);
                        else if (InstantKeys.Contains(key) && DateTimeOffset.TryParse(s, CultureInfo.InvariantCulture, DateTimeStyles.None, out var at))
                        {
                            var local = TimeZoneInfo.ConvertTime(at, zone);
                            o[key] = local.ToString("yyyy-MM-dd'T'HH:mm:ss", CultureInfo.InvariantCulture) + Offset(local.Offset);
                        }
                    }
                }
                break;
        }
    }

    private static string Local(DateTime wall, TimeZoneInfo zone) =>
        wall.ToString("yyyy-MM-dd'T'HH:mm", CultureInfo.InvariantCulture) + Offset(zone.GetUtcOffset(DateTime.SpecifyKind(wall, DateTimeKind.Unspecified)));

    private static string FromUtc(long ms, JsonNode? zoneOffsetMin, TimeZoneInfo zone)
    {
        var at = DateTimeOffset.FromUnixTimeMilliseconds(ms);
        var offset = zoneOffsetMin is JsonValue z && z.TryGetValue<int>(out var min) ? TimeSpan.FromMinutes(min) : zone.GetUtcOffset(at);
        var local = at.ToOffset(offset);
        return local.ToString("yyyy-MM-dd'T'HH:mm", CultureInfo.InvariantCulture) + Offset(offset);
    }

    private static string Offset(TimeSpan o) => (o < TimeSpan.Zero ? "-" : "+") + o.Duration().ToString(@"hh\:mm", CultureInfo.InvariantCulture);

    private static string ZoneName(TimeZoneInfo zone) =>
        zone.HasIanaId ? zone.Id : TimeZoneInfo.TryConvertWindowsIdToIanaId(zone.Id, out var iana) ? iana : zone.Id;

    /// <summary>A time a tool is given, as İz's naive local form: yyyy-MM-ddTHH:mm as it is, or with an offset turned
    /// into the user's local time (what the reads give is taken back).</summary>
    public static DateTime ParseInput(string s, TimeZoneInfo zone)
    {
        if (DateTime.TryParseExact(s, "yyyy-MM-dd'T'HH:mm", CultureInfo.InvariantCulture, DateTimeStyles.None, out var t)) return t;
        if (DateTimeOffset.TryParseExact(s, ["yyyy-MM-dd'T'HH:mmzzz", "yyyy-MM-dd'T'HH:mm:sszzz"], CultureInfo.InvariantCulture, DateTimeStyles.None, out var at))
            return TimeZoneInfo.ConvertTime(at, zone).DateTime;
        throw new ArgumentException($"time {s} is not yyyy-MM-ddTHH:mm (with or without an offset such as +03:00)");
    }
}
