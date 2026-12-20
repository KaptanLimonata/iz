using System.Net;
using System.Text;
using IzBridge.Core;
using IzBridge.Http;
using Xunit;

namespace IzBridge.Tests;

/// <summary>Tests that set process-wide environment variables: run alone, after the parallel ones.</summary>
[CollectionDefinition("process environment", DisableParallelization = true)]
public sealed class ProcessEnvironmentCollection;

/// <summary>
/// Under ASPNETCORE_ENVIRONMENT=Development ASP.NET's developer exception page would put the stack trace and local
/// paths in a 500 body, out through the Duet tunnel. The bridge runs as Production whatever the variable says.
/// </summary>
[Collection("process environment")]
public class EnvironmentTests
{
    [Fact]
    public async Task Under_a_Development_variable_a_500_carries_no_stack_trace_and_no_path()
    {
        var before = Environment.GetEnvironmentVariable("ASPNETCORE_ENVIRONMENT");
        Environment.SetEnvironmentVariable("ASPNETCORE_ENVIRONMENT", "Development");
        try
        {
            var cfg = DuetConfig.Parse("""{"allowedCidrs":["160.79.104.0/21"],"clientIpHeader":"X-Forwarded-For","funnelPort":443}""", _ => { });
            // the access log throws on the refused request, before the answer starts: an unhandled exception, 500
            await using var app = BridgeHost.Build(new EntryOptions(0, 0, "local-secret", () => "duet-secret", cfg), new Rig().Bridge,
                _ => throw new IOException("access log failed"));
            await app.StartAsync();
            using var http = new HttpClient();
            var req = new HttpRequestMessage(HttpMethod.Post, new Uri(new Uri(app.Urls.ToArray()[1]), "/mcp/wrong"))
            {
                Content = new StringContent("""{"jsonrpc":"2.0","id":1,"method":"tools/list"}""", Encoding.UTF8, "application/json"),
            };
            req.Headers.Accept.ParseAdd("text/plain");
            req.Headers.Add("X-Forwarded-For", "160.79.104.10");
            var res = await http.SendAsync(req);
            var body = await res.Content.ReadAsStringAsync();
            Assert.Equal(HttpStatusCode.InternalServerError, res.StatusCode);
            Assert.DoesNotContain("access log failed", body);
            Assert.DoesNotContain("IzBridge", body);
            Assert.DoesNotContain(" at ", body);
            Assert.DoesNotContain(@":\", body);
            Assert.Equal("", body);
            Assert.Equal("Production", app.Environment.EnvironmentName);
        }
        finally { Environment.SetEnvironmentVariable("ASPNETCORE_ENVIRONMENT", before); }
    }
}
