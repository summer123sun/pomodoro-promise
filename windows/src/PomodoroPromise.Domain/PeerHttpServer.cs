using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.Encodings.Web;
using System.Text.Json;
using System.Text.Json.Nodes;

namespace PomodoroPromise.Domain;

/// <summary>
/// 对等同步监听端点：零依赖最小 HTTP/1.1（TcpListener 手写解析，避免 HttpListener 的 URL ACL 限制）。
///
/// 协议（双端对等，无权威端）：
///   GET  /api/peer/ping  → { ok:true, app:"pomodoro-promise", protocol:1 }
///   POST /api/peer/sync  → 请求体 { snapshot: { path: envelope } }
///                          响应   { ok:true, protocol:1, snapshot: { path: 合并后 envelope } }
/// 配置了配对令牌时，/api/peer/sync 需要 Authorization: Bearer &lt;token&gt;。
/// </summary>
public sealed class PeerHttpServer : IDisposable
{
    public const string AppName = "pomodoro-promise";
    private const int MaxHeaderBytes = 64 * 1024;
    private const int MaxBodyBytes = 8 * 1024 * 1024;

    private static readonly JsonSerializerOptions JsonOptions = new()
    {
        Encoder = JavaScriptEncoder.UnsafeRelaxedJsonEscaping,
        WriteIndented = false
    };

    private readonly int _requestedPort;
    private readonly Func<string> _tokenProvider;
    private readonly Func<JsonObject, JsonObject> _onSync;
    private readonly IPAddress[]? _explicitBindAddresses;
    private readonly object _gate = new();
    private readonly List<TcpListener> _listeners = new();
    private readonly List<IPAddress> _boundAddresses = new();
    private CancellationTokenSource? _cts;
    private bool _running;

    /// <param name="bindAddresses">显式指定绑定地址（测试/诊断用）。为 null 时按本机私有网段地址自动选择。</param>
    public PeerHttpServer(int port, Func<string> tokenProvider, Func<JsonObject, JsonObject> onSync, IEnumerable<IPAddress>? bindAddresses = null)
    {
        _requestedPort = port;
        _tokenProvider = tokenProvider;
        _onSync = onSync;
        _explicitBindAddresses = bindAddresses?.ToArray();
    }

    /// <summary>实际监听端口（构造传 0 时由系统分配）。</summary>
    public int Port { get; private set; }

    public bool Running
    {
        get { lock (_gate) return _running; }
    }

    /// <summary>实际绑定成功的本地监听地址（逐个私有网段地址绑定，不含 0.0.0.0 通配地址）。</summary>
    public IReadOnlyList<IPAddress> BoundAddresses
    {
        get { lock (_gate) return _boundAddresses.ToArray(); }
    }

    public void Start()
    {
        lock (_gate)
        {
            if (_running) return;
            List<IPAddress> candidates = ResolveBindAddresses();
            var listeners = new List<TcpListener>();
            int port = _requestedPort;
            try
            {
                foreach (IPAddress address in candidates)
                {
                    var listener = new TcpListener(address, port);
                    TrySetExclusiveAddressUse(listener);
                    try
                    {
                        listener.Start();
                    }
                    catch (SocketException)
                    {
                        // 该地址上的端口被占用或不可用：跳过它，不影响其它地址
                        continue;
                    }
                    listeners.Add(listener);
                    int actual = ((IPEndPoint)listener.LocalEndpoint).Port;
                    if (port <= 0) port = actual; // 端口由系统分配时，其余地址统一使用同一个实际端口
                }
            }
            catch
            {
                foreach (TcpListener listener in listeners)
                {
                    try { listener.Stop(); } catch (Exception) { }
                }
                throw;
            }

            if (listeners.Count == 0)
            {
                throw new InvalidOperationException(
                    "端口 " + _requestedPort + " 在本机的局域网地址上都无法绑定（可能已被其他程序占用）");
            }

            _listeners.AddRange(listeners);
            foreach (TcpListener listener in listeners)
            {
                _boundAddresses.Add(((IPEndPoint)listener.LocalEndpoint).Address);
            }
            Port = ((IPEndPoint)listeners[0].LocalEndpoint).Port;
            _cts = new CancellationTokenSource();
            _running = true;
            CancellationToken token = _cts.Token;
            _ = Task.Run(() => AcceptLoopAsync(listeners, token));
        }
    }

    /// <summary>确定要绑定的地址集合：显式指定优先，否则取本机私有网段地址（无则拒绝监听）。</summary>
    private List<IPAddress> ResolveBindAddresses()
    {
        if (_explicitBindAddresses is not null)
        {
            return new List<IPAddress>(_explicitBindAddresses);
        }
        List<IPAddress> result = BindCandidates();
        if (!result.Any(ip => IsPrivateIPv4(ip)))
        {
            throw new InvalidOperationException(
                "本机没有可用的局域网地址，无法开启监听；请先接入局域网（Wi-Fi 或有线网络）后在「设置 → 局域网同步」里重试");
        }
        return result;
    }

    private static void TrySetExclusiveAddressUse(TcpListener listener)
    {
        try { listener.ExclusiveAddressUse = true; } catch (Exception) { }
    }

    public void Stop()
    {
        List<TcpListener> listeners;
        CancellationTokenSource? cts;
        lock (_gate)
        {
            if (!_running) return;
            _running = false;
            listeners = new List<TcpListener>(_listeners);
            _listeners.Clear();
            _boundAddresses.Clear();
            cts = _cts;
            _cts = null;
        }
        try { cts?.Cancel(); } catch (Exception) { }
        foreach (TcpListener listener in listeners)
        {
            try { listener.Stop(); } catch (Exception) { }
        }
        cts?.Dispose();
    }

    private async Task AcceptLoopAsync(List<TcpListener> listeners, CancellationToken token)
    {
        var pending = new List<Task<AcceptResult>>();
        foreach (TcpListener listener in listeners)
        {
            pending.Add(AcceptOneAsync(listener, token));
        }
        while (!token.IsCancellationRequested)
        {
            Task<AcceptResult> finished = await Task.WhenAny(pending).ConfigureAwait(false);
            pending.Remove(finished);
            AcceptResult result = await finished.ConfigureAwait(false);
            if (result.Client is not null)
            {
                TcpClient client = result.Client;
                _ = Task.Run(() => HandleClientAsync(client), CancellationToken.None);
            }
            if (!result.Failed)
            {
                // 单次 accept 失败（SocketException）后重新挂上该监听器
                pending.Add(AcceptOneAsync(result.Listener, token));
            }
            else if (pending.Count == 0)
            {
                break; // 全部监听器都已失效
            }
        }
    }

    private async Task<AcceptResult> AcceptOneAsync(TcpListener listener, CancellationToken token)
    {
        try
        {
            TcpClient client = await listener.AcceptTcpClientAsync(token).ConfigureAwait(false);
            return new AcceptResult(listener, client, false);
        }
        catch (OperationCanceledException)
        {
            return new AcceptResult(listener, null, true);
        }
        catch (ObjectDisposedException)
        {
            return new AcceptResult(listener, null, true);
        }
        catch (SocketException)
        {
            return new AcceptResult(listener, null, token.IsCancellationRequested);
        }
    }

    private readonly struct AcceptResult
    {
        public AcceptResult(TcpListener listener, TcpClient? client, bool failed)
        {
            Listener = listener;
            Client = client;
            Failed = failed;
        }

        public TcpListener Listener { get; }
        public TcpClient? Client { get; }
        public bool Failed { get; }
    }

    private async Task HandleClientAsync(TcpClient client)
    {
        using (client)
        {
            NetworkStream? stream = null;
            try
            {
                client.NoDelay = true;
                stream = client.GetStream();
                stream.ReadTimeout = 10000;
                stream.WriteTimeout = 10000;
                Request? request = ReadRequest(stream);
                if (request is null) return;
                Response response = Route(request);
                WriteResponse(stream, response.Status, response.Body);
            }
            catch (PeerHttpException ex)
            {
                TryWriteError(stream, ex.Status, ex.Message);
            }
            catch (IOException)
            {
                // 对端断开或超时，忽略
            }
            catch (Exception ex)
            {
                TryWriteError(stream, 500, "处理同步请求失败：" + ex.Message);
            }
        }
        await Task.CompletedTask;
    }

    private static void TryWriteError(NetworkStream? stream, int status, string message)
    {
        if (stream is null) return;
        try
        {
            stream.WriteTimeout = 2000;
            var body = new JsonObject
            {
                ["ok"] = false,
                ["error"] = message
            };
            WriteResponse(stream, status, body);
        }
        catch (Exception)
        {
            // 无法回复时忽略
        }
    }

    private Response Route(Request request)
    {
        if (request.Method == "GET" && request.Path == "/api/peer/ping")
        {
            return new Response(200, new JsonObject
            {
                ["ok"] = true,
                ["app"] = AppName,
                ["protocol"] = PeerLedger.ProtocolVersion
            });
        }

        if (request.Path == "/api/peer/sync")
        {
            if (request.Method != "POST")
            {
                throw new PeerHttpException(405, "仅支持 POST");
            }

            EnsureAuthorized(request);
            string bodyText = Encoding.UTF8.GetString(request.Body);
            JsonNode? parsed;
            try
            {
                parsed = bodyText.Length == 0 ? null : JsonNode.Parse(bodyText);
            }
            catch (JsonException)
            {
                throw new PeerHttpException(400, "请求体不是合法 JSON");
            }
            if (parsed is not JsonObject body || body["snapshot"] is not JsonObject snapshot)
            {
                throw new PeerHttpException(400, "请求缺少 snapshot 对象");
            }

            JsonObject merged = _onSync(SymmetricMerge.NormalizeSnapshot(snapshot));
            return new Response(200, new JsonObject
            {
                ["ok"] = true,
                ["protocol"] = PeerLedger.ProtocolVersion,
                ["snapshot"] = merged
            });
        }

        throw new PeerHttpException(404, "未知接口");
    }

    private void EnsureAuthorized(Request request)
    {
        string token = (_tokenProvider() ?? "").Trim();
        if (token.Length == 0)
        {
            // 未设置配对令牌 = 不开放写入权限：拒绝所有来稿
            throw new PeerHttpException(401, "电脑端尚未设置配对令牌，请在「设置 → 局域网同步」里填写后再开启监听");
        }
        if (!request.Headers.TryGetValue("Authorization", out string? header))
        {
            throw new PeerHttpException(401, "需要配对令牌");
        }
        string value = header.Trim();
        const string prefix = "Bearer ";
        if (!value.StartsWith(prefix, StringComparison.OrdinalIgnoreCase))
        {
            throw new PeerHttpException(401, "配对令牌格式不正确");
        }
        string supplied = value.Substring(prefix.Length).Trim();
        byte[] expected = Encoding.UTF8.GetBytes(token);
        byte[] actual = Encoding.UTF8.GetBytes(supplied);
        // 定长比较避免时序侧信道；长度不同也走同一条拒绝路径
        bool matched = expected.Length == actual.Length && CryptographicOperations.FixedTimeEquals(expected, actual);
        if (!matched)
        {
            throw new PeerHttpException(401, "配对令牌不正确");
        }
    }

    // ---------------- 最小 HTTP 解析 ----------------

    private sealed class Request
    {
        public string Method { get; init; } = "";
        public string Path { get; init; } = "";
        public Dictionary<string, string> Headers { get; } = new(StringComparer.OrdinalIgnoreCase);
        public byte[] Body { get; init; } = Array.Empty<byte>();
    }

    private sealed class Response
    {
        public Response(int status, JsonObject body)
        {
            Status = status;
            Body = body;
        }

        public int Status { get; }
        public JsonObject Body { get; }
    }

    private sealed class PeerHttpException : Exception
    {
        public PeerHttpException(int status, string message) : base(message)
        {
            Status = status;
        }

        public int Status { get; }
    }

    private static Request? ReadRequest(NetworkStream stream)
    {
        var raw = new MemoryStream();
        var buffer = new byte[8192];
        int headerEnd = -1;
        byte[] bytes = Array.Empty<byte>();

        while (headerEnd < 0)
        {
            int read = stream.Read(buffer, 0, buffer.Length);
            if (read <= 0)
            {
                if (raw.Length == 0) return null;
                throw new PeerHttpException(400, "请求不完整");
            }
            raw.Write(buffer, 0, read);
            if (raw.Length > MaxHeaderBytes + MaxBodyBytes)
            {
                throw new PeerHttpException(413, "请求过大");
            }
            bytes = raw.ToArray();
            headerEnd = IndexOfHeaderEnd(bytes, 0);
            if (headerEnd < 0 && bytes.Length > MaxHeaderBytes)
            {
                throw new PeerHttpException(413, "请求头过大");
            }
        }

        string headerText = Encoding.ASCII.GetString(bytes, 0, headerEnd);
        string[] lines = headerText.Split(new[] { "\r\n" }, StringSplitOptions.None);
        if (lines.Length == 0) throw new PeerHttpException(400, "缺少请求行");
        string[] parts = lines[0].Split(' ');
        if (parts.Length < 2) throw new PeerHttpException(400, "请求行格式不正确");

        string method = parts[0].ToUpperInvariant();
        string target = parts[1];
        int q = target.IndexOf('?');
        string path = q >= 0 ? target.Substring(0, q) : target;

        var headers = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
        for (int i = 1; i < lines.Length; i++)
        {
            string line = lines[i];
            if (line.Length == 0) continue;
            int colon = line.IndexOf(':');
            if (colon <= 0) continue;
            string name = line.Substring(0, colon).Trim();
            string value = line.Substring(colon + 1).Trim();
            headers[name] = value;
        }

        int contentLength = 0;
        if (headers.TryGetValue("Content-Length", out string? lengthText))
        {
            if (!int.TryParse(lengthText, out contentLength) || contentLength < 0)
            {
                throw new PeerHttpException(400, "Content-Length 不合法");
            }
            if (contentLength > MaxBodyBytes)
            {
                throw new PeerHttpException(413, "请求体过大");
            }
        }
        else if (headers.TryGetValue("Transfer-Encoding", out string? transfer)
            && transfer.Length > 0
            && !string.Equals(transfer, "identity", StringComparison.OrdinalIgnoreCase))
        {
            throw new PeerHttpException(400, "不支持分块请求体");
        }

        var body = new byte[contentLength];
        int bodyStart = headerEnd + 4;
        int available = bytes.Length - bodyStart;
        int copied = Math.Min(available, contentLength);
        if (copied > 0) Buffer.BlockCopy(bytes, bodyStart, body, 0, copied);
        int offset = copied;
        while (offset < contentLength)
        {
            int read = stream.Read(body, offset, contentLength - offset);
            if (read <= 0) throw new PeerHttpException(400, "请求体不完整");
            offset += read;
        }

        Request request = new()
        {
            Method = method,
            Path = path,
            Body = body
        };
        foreach (var kv in headers) request.Headers[kv.Key] = kv.Value;
        return request;
    }

    private static int IndexOfHeaderEnd(byte[] bytes, int start)
    {
        for (int i = start; i + 3 < bytes.Length; i++)
        {
            if (bytes[i] == 13 && bytes[i + 1] == 10 && bytes[i + 2] == 13 && bytes[i + 3] == 10)
            {
                return i;
            }
        }
        return -1;
    }

    private static void WriteResponse(NetworkStream stream, int status, JsonObject body)
    {
        string reason = status switch
        {
            200 => "OK",
            400 => "Bad Request",
            401 => "Unauthorized",
            404 => "Not Found",
            405 => "Method Not Allowed",
            413 => "Payload Too Large",
            500 => "Internal Server Error",
            _ => "Error"
        };
        byte[] payload = Encoding.UTF8.GetBytes(body.ToJsonString(JsonOptions));
        string header = "HTTP/1.1 " + status + " " + reason + "\r\n"
            + "Content-Type: application/json; charset=utf-8\r\n"
            + "Content-Length: " + payload.Length + "\r\n"
            + "Connection: close\r\n"
            + "\r\n";
        byte[] head = Encoding.ASCII.GetBytes(header);
        stream.Write(head, 0, head.Length);
        stream.Write(payload, 0, payload.Length);
        stream.Flush();
    }

    /// <summary>本机可用于局域网访问的地址列表（无局域网地址时回退 127.0.0.1）。对外行为保持不变。</summary>
    public static List<string> LocalAddresses(int port)
    {
        var result = new List<string>();
        foreach (IPAddress address in EnumerateUpIpv4Addresses())
        {
            string ip = address.ToString();
            if (ip.StartsWith("169.254.", StringComparison.Ordinal)) continue;
            string url = "http://" + ip + ":" + port;
            if (!result.Contains(url)) result.Add(url);
        }
        if (result.Count == 0) result.Add("http://127.0.0.1:" + port);
        result.Sort(StringComparer.Ordinal);
        return result;
    }

    /// <summary>本机私有网段（10.0.0.0/8、172.16.0.0/12、192.168.0.0/16）的 IPv4 地址。</summary>
    public static List<IPAddress> PrivateLocalAddresses()
    {
        var result = new List<IPAddress>();
        foreach (IPAddress address in EnumerateUpIpv4Addresses())
        {
            if (IsPrivateIPv4(address)) result.Add(address);
        }
        return result;
    }

    /// <summary>监听时尝试绑定的地址集合：私有网段地址 + 本机回环（回环仅本机可达，不对外暴露）。</summary>
    public static List<IPAddress> BindCandidates()
    {
        List<IPAddress> result = PrivateLocalAddresses();
        result.Add(IPAddress.Loopback);
        return result;
    }

    /// <summary>是否为 RFC1918 私有网段 IPv4 地址（10/8、172.16-31/12、192.168/16）。</summary>
    public static bool IsPrivateIPv4(IPAddress address)
    {
        if (address.AddressFamily != AddressFamily.InterNetwork) return false;
        byte[] bytes = address.GetAddressBytes();
        if (bytes[0] == 10) return true;
        if (bytes[0] == 172 && bytes[1] >= 16 && bytes[1] <= 31) return true;
        if (bytes[0] == 192 && bytes[1] == 168) return true;
        return false;
    }

    /// <summary>枚举处于 Up 状态、非回环接口的 IPv4 单播地址。</summary>
    private static List<IPAddress> EnumerateUpIpv4Addresses()
    {
        var result = new List<IPAddress>();
        try
        {
            foreach (NetworkInterface ni in NetworkInterface.GetAllNetworkInterfaces())
            {
                if (ni.OperationalStatus != OperationalStatus.Up) continue;
                if (ni.NetworkInterfaceType == NetworkInterfaceType.Loopback) continue;
                foreach (UnicastIPAddressInformation ua in ni.GetIPProperties().UnicastAddresses)
                {
                    if (ua.Address.AddressFamily != AddressFamily.InterNetwork) continue;
                    if (!result.Contains(ua.Address)) result.Add(ua.Address);
                }
            }
        }
        catch (Exception)
        {
            // 网络接口枚举失败时按空列表处理
        }
        return result;
    }

    public void Dispose()
    {
        Stop();
    }
}
