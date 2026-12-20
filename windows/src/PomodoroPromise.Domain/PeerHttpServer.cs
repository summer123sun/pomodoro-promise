using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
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
    private readonly object _gate = new();
    private TcpListener? _listener;
    private CancellationTokenSource? _cts;
    private bool _running;

    public PeerHttpServer(int port, Func<string> tokenProvider, Func<JsonObject, JsonObject> onSync)
    {
        _requestedPort = port;
        _tokenProvider = tokenProvider;
        _onSync = onSync;
    }

    /// <summary>实际监听端口（构造传 0 时由系统分配）。</summary>
    public int Port { get; private set; }

    public bool Running
    {
        get { lock (_gate) return _running; }
    }

    public void Start()
    {
        lock (_gate)
        {
            if (_running) return;
            var listener = new TcpListener(IPAddress.Any, _requestedPort);
            listener.Start();
            _listener = listener;
            Port = ((IPEndPoint)listener.LocalEndpoint).Port;
            _cts = new CancellationTokenSource();
            _running = true;
            CancellationToken token = _cts.Token;
            _ = Task.Run(() => AcceptLoopAsync(listener, token));
        }
    }

    public void Stop()
    {
        TcpListener? listener;
        CancellationTokenSource? cts;
        lock (_gate)
        {
            if (!_running) return;
            _running = false;
            listener = _listener;
            cts = _cts;
            _listener = null;
            _cts = null;
        }
        try { cts?.Cancel(); } catch (Exception) { }
        try { listener?.Stop(); } catch (Exception) { }
        cts?.Dispose();
    }

    private async Task AcceptLoopAsync(TcpListener listener, CancellationToken token)
    {
        while (!token.IsCancellationRequested)
        {
            TcpClient client;
            try
            {
                client = await listener.AcceptTcpClientAsync(token).ConfigureAwait(false);
            }
            catch (OperationCanceledException)
            {
                break;
            }
            catch (ObjectDisposedException)
            {
                break;
            }
            catch (SocketException)
            {
                if (token.IsCancellationRequested) break;
                continue;
            }
            _ = Task.Run(() => HandleClientAsync(client), CancellationToken.None);
        }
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
        if (token.Length == 0) return;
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
        if (!string.Equals(supplied, token, StringComparison.Ordinal))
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

    /// <summary>本机可用于局域网访问的地址列表（无局域网地址时回退 127.0.0.1）。</summary>
    public static List<string> LocalAddresses(int port)
    {
        var result = new List<string>();
        try
        {
            foreach (NetworkInterface ni in NetworkInterface.GetAllNetworkInterfaces())
            {
                if (ni.OperationalStatus != OperationalStatus.Up) continue;
                if (ni.NetworkInterfaceType == NetworkInterfaceType.Loopback) continue;
                foreach (UnicastIPAddressInformation ua in ni.GetIPProperties().UnicastAddresses)
                {
                    if (ua.Address.AddressFamily != AddressFamily.InterNetwork) continue;
                    string ip = ua.Address.ToString();
                    if (ip.StartsWith("169.254.", StringComparison.Ordinal)) continue;
                    string url = "http://" + ip + ":" + port;
                    if (!result.Contains(url)) result.Add(url);
                }
            }
        }
        catch (Exception)
        {
            // 网络接口枚举失败时回退本机地址
        }
        if (result.Count == 0) result.Add("http://127.0.0.1:" + port);
        result.Sort(StringComparer.Ordinal);
        return result;
    }

    public void Dispose()
    {
        Stop();
    }
}
