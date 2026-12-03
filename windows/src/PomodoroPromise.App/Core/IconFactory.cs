using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace PomodoroPromise.App.Core;

/// <summary>
/// 从入库的 app.ico 取指定尺寸的帧，供窗口图标与托盘图标使用。
/// 该 .ico 由 windows/tools/IconGen 程序化生成（不是第三方资源）。
/// </summary>
public static class IconFactory
{
    private static readonly Dictionary<int, BitmapSource> Cache = new();

    /// <summary>取指定像素尺寸的图标帧；找不到时返回第一帧。</summary>
    public static BitmapSource Load(int size)
    {
        if (Cache.TryGetValue(size, out BitmapSource? cached)) return cached;

        BitmapSource source;
        try
        {
            var uri = new Uri("pack://application:,,,/app.ico", UriKind.Absolute);
            var decoder = BitmapDecoder.Create(uri, BitmapCreateOptions.None, BitmapCacheOption.OnLoad);
            BitmapSource? picked = null;
            foreach (BitmapFrame frame in decoder.Frames)
            {
                if (frame.PixelWidth == size) { picked = frame; break; }
            }
            source = picked ?? decoder.Frames[0];
        }
        catch (Exception)
        {
            source = System.Windows.Media.Imaging.BitmapSource.Create(1, 1, 96, 96, System.Windows.Media.PixelFormats.Pbgra32, null, new byte[4], 4);
        }

        Cache[size] = source;
        return source;
    }
}
