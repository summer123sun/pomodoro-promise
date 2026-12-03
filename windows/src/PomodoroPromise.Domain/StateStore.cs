using System.IO;
using System.Text;

namespace PomodoroPromise.Domain;

/// <summary>
/// 状态读写 + 原子写 + 损坏备份。
/// 与 server/store.js **逐函数一一对应**：load / save / clearCache / ensureDir，
/// 损坏时重命名为 .corrupt-&lt;epochMs&gt; 并以初始状态启动。
/// </summary>
public sealed class StateStore
{
    private readonly IClock _clock;
    private AppState? _cache;

    public StateStore(string dataFile, IClock clock)
    {
        DataFile = dataFile;
        _clock = clock;
    }

    public string DataFile { get; }

    /// <summary>最近一次损坏备份的路径（供 UI 提示）。</summary>
    public string? LastCorruptBackupPath { get; private set; }

    /// <summary>
    /// 默认数据文件：%APPDATA%\PomodoroPromise\state.json（磁盘路径用 ASCII）。
    /// 可用环境变量 PP_DATA_FILE 覆盖（与服务端 server/config.js 的约定同名），
    /// 便于自动化验证跑在隔离的数据文件上，不污染用户真实数据。
    /// </summary>
    public static string DefaultDataFile()
    {
        string? overridePath = Environment.GetEnvironmentVariable("PP_DATA_FILE");
        if (!string.IsNullOrWhiteSpace(overridePath))
        {
            return Path.GetFullPath(overridePath);
        }
        string appData = Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData);
        return Path.Combine(appData, "PomodoroPromise", "state.json");
    }

    /// <summary>读取状态；文件不存在返回 null；损坏则备份并返回 null。</summary>
    public AppState? Load()
    {
        if (_cache is not null) return _cache;
        if (!File.Exists(DataFile)) return null;

        try
        {
            string text = File.ReadAllText(DataFile, Encoding.UTF8);
            _cache = StateJson.Deserialize(text);
            return _cache;
        }
        catch (Exception)
        {
            string backup = DataFile + ".corrupt-" + _clock.UnixMilliseconds;
            try
            {
                File.Move(DataFile, backup);
            }
            catch (Exception)
            {
                // 备份失败不阻断：以初始状态启动
            }
            LastCorruptBackupPath = backup;
            _cache = null;
            return null;
        }
    }

    /// <summary>原子写：先写临时文件，再原子替换覆盖目标文件。</summary>
    public AppState Save(AppState state)
    {
        EnsureDir(DataFile);
        string tmp = DataFile + ".tmp";
        File.WriteAllText(tmp, StateJson.Serialize(state), new UTF8Encoding(false));
        AtomicReplace(tmp, DataFile);
        _cache = state;
        return state;
    }

    public void ClearCache()
    {
        _cache = null;
    }

    public static void EnsureDir(string file)
    {
        string? dir = Path.GetDirectoryName(Path.GetFullPath(file));
        if (!string.IsNullOrEmpty(dir))
        {
            Directory.CreateDirectory(dir);
        }
    }

    /// <summary>原子替换：优先 File.Replace（NTFS 原子），失败回退 File.Move(overwrite)。</summary>
    private static void AtomicReplace(string tmp, string target)
    {
        if (File.Exists(target))
        {
            try
            {
                File.Replace(tmp, target, null);
                return;
            }
            catch (Exception)
            {
                // 回退
            }
        }
        File.Move(tmp, target, true);
    }
}
