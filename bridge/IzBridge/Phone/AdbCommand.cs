using System.Text.RegularExpressions;

namespace IzBridge.Phone;

/// <summary>
/// The device command line for the one configured phone. Only that serial and the release authority are reachable;
/// the URI is built from <c>[A-Za-z0-9:/._?=&amp;-]</c> only and sits in single quotes; payloads go through stdin,
/// never the command line (claude-bridge.md section 1). On the PC side arguments are passed as a list, without a shell.
/// </summary>
public sealed partial class AdbCommand
{
    private readonly string _serial;

    /// <param name="serial">The phone's adb serial (<c>adb devices</c>): a USB serial, <c>emulator-5554</c> or <c>host:port</c>.</param>
    /// <exception cref="ArgumentException">the serial is empty or has a character outside <c>[A-Za-z0-9._:-]</c></exception>
    public AdbCommand(string serial)
    {
        if (!IsValidSerial(serial)) throw new ArgumentException("the phone serial must be 1-64 characters of [A-Za-z0-9._:-]");
        _serial = serial;
    }

    [GeneratedRegex("^[A-Za-z0-9:/._?=&-]+$")]
    private static partial Regex AllowedUri();

    /// <summary>Does not start with '-', so adb cannot read it as an option.</summary>
    [GeneratedRegex("^[A-Za-z0-9._:][A-Za-z0-9._:-]{0,63}$")]
    private static partial Regex AllowedSerial();

    public static bool IsValidSerial(string? serial) => serial != null && AllowedSerial().IsMatch(serial);

    public static string Uri(string path)
    {
        var uri = $"content://{ProviderContract.Authority}/{path}";
        if (!AllowedUri().IsMatch(uri)) throw new ArgumentException("device command contains a character outside [A-Za-z0-9:/._?=&-]");
        return uri;
    }

    /// <summary>The adb argument list for a provider read or write on the phone.</summary>
    public IReadOnlyList<string> Content(bool write, string path) =>
        ["-s", _serial, "shell", "content", write ? "write" : "read", "--uri", $"'{Uri(path)}'"];
}
