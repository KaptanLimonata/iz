using System.Diagnostics;
using System.Text;
using System.Text.Json.Nodes;

namespace IzBridge.Core;

/// <summary>Runs a program with arguments (no shell) and returns its exit code and output; tests use a fake.</summary>
public interface ICommandRunner { (int Code, string Output) Run(string file, IReadOnlyList<string> args); }

public sealed class ProcessRunner(TimeSpan? timeout = null) : ICommandRunner
{
    private static readonly TimeSpan DefaultTimeout = TimeSpan.FromSeconds(60);

    public (int Code, string Output) Run(string file, IReadOnlyList<string> args)
    {
        var psi = new ProcessStartInfo(file) { RedirectStandardOutput = true, RedirectStandardError = true, UseShellExecute = false, StandardOutputEncoding = Encoding.UTF8 };
        foreach (var a in args) psi.ArgumentList.Add(a);
        using var p = Process.Start(psi) ?? throw new InvalidOperationException($"{file} did not start");
        var output = p.StandardOutput.ReadToEndAsync();
        var error = p.StandardError.ReadToEndAsync();
        if (!p.WaitForExit(timeout ?? DefaultTimeout)) { p.Kill(true); return (-1, "timed out"); }
        return (p.ExitCode, output.Result + error.Result);
    }
}

/// <summary>The Tailscale checks <c>setup</c> and <c>phone pair</c> share: installed, signed in, and this computer's
/// MagicDNS name (without the trailing dot). Says what to do and returns null when one is missing.</summary>
public static class TailscaleCheck
{
    /// <summary>The command's result, or null when the program could not be started (not installed).</summary>
    public static (int Code, string Output)? Try(ICommandRunner runner, string exe, params string[] args)
    {
        try { return runner.Run(exe, args); }
        catch (Exception e) when (e is System.ComponentModel.Win32Exception or FileNotFoundException or InvalidOperationException) { return null; }
    }

    /// <summary>The name when Tailscale runs and is signed in, else null. What to do goes to <paramref name="output"/>;
    /// null says nothing.</summary>
    public static string? DnsName(ICommandRunner runner, string exe, TextWriter? output)
    {
        var version = Try(runner, exe, "version");
        if (version is not { Code: 0 })
        {
            output?.WriteLine("Tailscale kurulu değil. https://tailscale.com/download/windows adresinden kur, `tailscale up` ile oturum aç, sonra bu komutu yeniden çalıştır.");
            return null;
        }
        var status = Try(runner, exe, "status", "--json");
        string? state = null, dns = null;
        try
        {
            var j = status is { Code: 0 } s ? JsonNode.Parse(s.Output) : null;
            state = j?["BackendState"]?.GetValue<string>();
            dns = j?["Self"]?["DNSName"]?.GetValue<string>()?.TrimEnd('.');
        }
        catch (System.Text.Json.JsonException) { }
        if (state != "Running" || string.IsNullOrEmpty(dns))
        {
            output?.WriteLine("Tailscale'de oturum açık değil. `tailscale up` çalıştırıp hesabınla gir, sonra bu komutu yeniden çalıştır.");
            return null;
        }
        return dns;
    }
}
