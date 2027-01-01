using System.Net;
using System.Net.Http;
using System.Text;
using System.Text.Json.Nodes;
using PomodoroPromise.Domain;
using Xunit;

namespace PomodoroPromise.Domain.Tests;

/// <summary>
/// 对等同步监听端点：鉴权（未设置配对令牌 = 拒绝写入）、绑定地址只限私有网段（不再绑 0.0.0.0）。
/// 监听只绑回环，避免测试依赖具体机器的局域网地址。
/// </summary>
public class PeerHttpServerTests
{
    /// <summary>TEST-NET-1，不是本机地址，绑定必然失败（用于验证"跳过不可用地址"）。</summary>
    private static readonly IPAddress UnusableAddress = IPAddress.Parse("192.0.2.1");

    private static PeerHttpServer StartServer(string token, params IPAddress[] addresses)
    {
        IPAddress[] bind = addresses.Length > 0 ? addresses : new[] { IPAddress.Loopback };
        var server = new PeerHttpServer(0, () => token, snapshot => snapshot, bind);
        server.Start();
        return server;
    }

    private static async Task<(int Status, JsonObject Body)> PostSyncAsync(int port, string? token)
    {
        using var client = new HttpClient { Timeout = TimeSpan.FromSeconds(10) };
        using var request = new HttpRequestMessage(HttpMethod.Post, "http://127.0.0.1:" + port + "/api/peer/sync");
        if (token is not null)
        {
            request.Headers.TryAddWithoutValidation("Authorization", "Bearer " + token);
        }
        var payload = new JsonObject { ["snapshot"] = new JsonObject() };
        request.Content = new StringContent(payload.ToJsonString(), Encoding.UTF8, "application/json");
        using HttpResponseMessage response = await client.SendAsync(request);
        string text = await response.Content.ReadAsStringAsync();
        JsonObject body = JsonNode.Parse(text) as JsonObject ?? new JsonObject();
        return ((int)response.StatusCode, body);
    }

    private static async Task<(int Status, JsonObject Body)> GetPingAsync(int port)
    {
        using var client = new HttpClient { Timeout = TimeSpan.FromSeconds(10) };
        using HttpResponseMessage response = await client.GetAsync("http://127.0.0.1:" + port + "/api/peer/ping");
        string text = await response.Content.ReadAsStringAsync();
        JsonObject body = JsonNode.Parse(text) as JsonObject ?? new JsonObject();
        return ((int)response.StatusCode, body);
    }

    [Fact]
    public async Task Sync_WithoutConfiguredToken_IsRejected401()
    {
        using PeerHttpServer server = StartServer("");
        Assert.True(server.Running);

        var (status, body) = await PostSyncAsync(server.Port, null);

        Assert.Equal(401, status);
        Assert.False(body["ok"]!.GetValue<bool>());
        Assert.Contains("尚未设置配对令牌", body["error"]!.GetValue<string>());
    }

    [Fact]
    public async Task Sync_WithoutConfiguredToken_RejectsEvenWhenClientSendsToken()
    {
        using PeerHttpServer server = StartServer("   ");

        var (status, body) = await PostSyncAsync(server.Port, "whatever");

        Assert.Equal(401, status);
        Assert.Contains("尚未设置配对令牌", body["error"]!.GetValue<string>());
    }

    [Fact]
    public async Task Sync_WithWrongToken_IsRejected401()
    {
        using PeerHttpServer server = StartServer("pair-token");

        var (status, body) = await PostSyncAsync(server.Port, "wrong-token");

        Assert.Equal(401, status);
        Assert.False(body["ok"]!.GetValue<bool>());
        Assert.Contains("配对令牌不正确", body["error"]!.GetValue<string>());
    }

    [Fact]
    public async Task Sync_WithCorrectToken_IsAccepted()
    {
        using PeerHttpServer server = StartServer("pair-token");

        var (status, body) = await PostSyncAsync(server.Port, "pair-token");

        Assert.Equal(200, status);
        Assert.True(body["ok"]!.GetValue<bool>());
    }

    [Fact]
    public async Task Ping_WithCorrectToken_ReturnsOk()
    {
        using PeerHttpServer server = StartServer("pair-token");

        var (status, body) = await GetPingAsync(server.Port);

        Assert.Equal(200, status);
        Assert.True(body["ok"]!.GetValue<bool>());
        Assert.Equal("pomodoro-promise", body["app"]!.GetValue<string>());
        Assert.Equal(1, body["protocol"]!.GetValue<int>());
    }

    [Fact]
    public void PrivateLocalAddresses_OnlyContainsPrivateIpv4Segments()
    {
        List<IPAddress> privates = PeerHttpServer.PrivateLocalAddresses();

        Assert.All(privates, ip => Assert.True(PeerHttpServer.IsPrivateIPv4(ip), "非私有网段地址：" + ip));
        Assert.DoesNotContain(privates, ip => ip.Equals(IPAddress.Any));
        Assert.DoesNotContain(privates, ip => ip.ToString().StartsWith("169.254.", StringComparison.Ordinal));
    }

    [Fact]
    public void LocalAddresses_NeverContainsWildcardOrLinkLocal()
    {
        List<string> urls = PeerHttpServer.LocalAddresses(4010);

        Assert.NotEmpty(urls);
        Assert.DoesNotContain(urls, url => url.Contains("0.0.0.0"));
        Assert.DoesNotContain(urls, url => url.Contains("169.254."));
        Assert.All(urls, url => Assert.StartsWith("http://", url));
    }

    [Fact]
    public void Start_BindsOnlyPrivateLanAndLoopback_NeverWildcard()
    {
        var server = new PeerHttpServer(0, () => "pair-token", snapshot => snapshot);

        if (PeerHttpServer.PrivateLocalAddresses().Count == 0)
        {
            // 本机没有私有网段地址：按设计拒绝监听，并给出中文原因
            InvalidOperationException ex = Assert.Throws<InvalidOperationException>(server.Start);
            Assert.Contains("没有可用的局域网地址", ex.Message);
            return;
        }

        using (server)
        {
            server.Start();
            Assert.True(server.Running);
            Assert.NotEmpty(server.BoundAddresses);
            foreach (IPAddress bound in server.BoundAddresses)
            {
                Assert.NotEqual(IPAddress.Any, bound);
                Assert.False(bound.ToString().StartsWith("169.254.", StringComparison.Ordinal));
                Assert.True(PeerHttpServer.IsPrivateIPv4(bound) || IPAddress.IsLoopback(bound), "绑定了非私有地址：" + bound);
            }
        }
    }

    [Fact]
    public void Start_SkipsUnusableAddress_AndKeepsTheOthers()
    {
        using PeerHttpServer server = StartServer("pair-token", UnusableAddress, IPAddress.Loopback);

        Assert.Single(server.BoundAddresses);
        Assert.Equal(IPAddress.Loopback, server.BoundAddresses[0]);
    }

    [Fact]
    public void Start_WhenNoAddressCanBind_ThrowsWithChineseReason()
    {
        var server = new PeerHttpServer(0, () => "pair-token", snapshot => snapshot, new[] { UnusableAddress });

        InvalidOperationException ex = Assert.Throws<InvalidOperationException>(server.Start);

        Assert.Contains("都无法绑定", ex.Message);
        Assert.False(server.Running);
    }

    [Fact]
    public void Stop_StopsAllListeners()
    {
        PeerHttpServer server = StartServer("pair-token", IPAddress.Loopback);
        server.Stop();

        Assert.False(server.Running);
        Assert.Empty(server.BoundAddresses);
    }
}
