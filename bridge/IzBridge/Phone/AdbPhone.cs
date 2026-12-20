using System.Diagnostics;
using System.Text;
using IzBridge.Core;

namespace IzBridge.Phone;

/// <summary>The real phone: adb on the PC, the phone by its serial. Without a serial the USB path is off: the phone
/// is never connected and every call says which setting is missing.</summary>
public sealed class AdbPhone(string adbPath, string? serial, TimeSpan? timeout = null) : IPhone
{
    private static readonly TimeSpan DefaultTimeout = TimeSpan.FromSeconds(30);

    private readonly AdbCommand? _command = serial == null ? null : new AdbCommand(serial);
    private readonly TimeSpan _timeout = timeout ?? DefaultTimeout;

    private AdbCommand Command => _command ?? throw new PhoneUnavailableException(BridgeConfig.PhoneSerialMissing);

    public bool IsConnected()
    {
        if (serial == null) return false;
        try
        {
            var (code, output) = Run(["devices"], null);
            return code == 0 && output.Split('\n').Any(l => l.Trim().StartsWith(serial + "\tdevice", StringComparison.Ordinal));
        }
        catch (PhoneUnavailableException) { return false; }
    }

    public string Read(string path)
    {
        var (code, output) = Run(Command.Content(write: false, path), null);
        if (code != 0) throw new PhoneUnavailableException($"adb read exited {code}");
        return output;
    }

    public void Write(string path, string payload)
    {
        var (code, _) = Run(Command.Content(write: true, path), payload);
        if (code != 0) throw new PhoneUnavailableException($"adb write exited {code}");
    }

    private (int Code, string Output) Run(IReadOnlyList<string> args, string? stdin)
    {
        var psi = new ProcessStartInfo(adbPath)
        {
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            RedirectStandardInput = stdin != null,
            UseShellExecute = false,
            StandardOutputEncoding = Encoding.UTF8,
        };
        foreach (var a in args) psi.ArgumentList.Add(a);
        try
        {
            using var p = Process.Start(psi) ?? throw new PhoneUnavailableException("adb did not start");
            if (stdin != null)
            {
                using var w = new StreamWriter(p.StandardInput.BaseStream, new UTF8Encoding(false));
                w.Write(stdin);
            }
            var output = p.StandardOutput.ReadToEndAsync();
            if (!p.WaitForExit(_timeout)) { p.Kill(true); throw new PhoneUnavailableException("adb timed out"); }
            return (p.ExitCode, output.Result);
        }
        catch (Exception e) when (e is not PhoneUnavailableException)
        {
            throw new PhoneUnavailableException("adb failed", e);
        }
    }
}
