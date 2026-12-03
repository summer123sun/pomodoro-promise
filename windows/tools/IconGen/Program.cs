using System.IO;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace PomodoroPromise.IconGen;

/// <summary>
/// 程序化生成应用图标 app.ico（番茄字形，多尺寸）。
/// 用法：dotnet run --project windows/tools/IconGen -- &lt;输出路径.ico&gt;
/// 产物为 PNG 压缩的 ICO 条目（Vista+ 支持），16/32/48/256 四档。
/// </summary>
internal static class Program
{
    private static readonly Color Tomato = Color.FromRgb(0xE4, 0x57, 0x2E);
    private static readonly Color Leaf = Color.FromRgb(0x3F, 0x7D, 0x58);
    private static readonly Color Paper = Color.FromRgb(0xF7, 0xF3, 0xEC);

    [STAThread]
    private static int Main(string[] args)
    {
        string outPath = args.Length > 0 ? args[0] : "app.ico";
        // 默认输出到应用工程根目录（pack URI 用全小写根路径，避免大小写歧义）
        int[] sizes = { 16, 32, 48, 256 };

        var pngs = new List<byte[]>();
        foreach (int size in sizes)
        {
            pngs.Add(RenderPng(size));
        }

        Directory.CreateDirectory(Path.GetDirectoryName(Path.GetFullPath(outPath))!);
        File.WriteAllBytes(outPath, BuildIco(sizes, pngs.ToArray()));

        Console.WriteLine("ICO written: " + outPath + " (" + new FileInfo(outPath).Length + " bytes)");
        return 0;
    }

    /// <summary>画一个番茄：红色果体 + 两片绿叶 + 果柄。</summary>
    private static byte[] RenderPng(int size)
    {
        var visual = new DrawingVisual();
        using (DrawingContext dc = visual.RenderOpen())
        {
            double s = size;

            // 纸感底衬（让图标在浅色任务栏上也有形）
            var bg = new EllipseGeometry(new Point(s / 2.0, s / 2.0), s * 0.47, s * 0.47);
            dc.DrawGeometry(new SolidColorBrush(Paper), new Pen(new SolidColorBrush(Color.FromRgb(0xE3, 0xDC, 0xD1)), Math.Max(1.0, s * 0.03)), bg);

            // 叶片（左）
            DrawLeaf(dc, new Point(s * 0.40, s * 0.20), s * 0.17, s * 0.075, -38);
            // 叶片（右）
            DrawLeaf(dc, new Point(s * 0.60, s * 0.20), s * 0.17, s * 0.075, 38);

            // 果柄
            var stem = new EllipseGeometry(new Point(s * 0.50, s * 0.14), s * 0.055, s * 0.10);
            dc.DrawGeometry(new SolidColorBrush(Leaf), null, stem);

            // 果体
            var body = new EllipseGeometry(new Point(s * 0.50, s * 0.58), s * 0.37, s * 0.34);
            dc.DrawGeometry(new SolidColorBrush(Tomato), null, body);

            // 高光
            var gloss = new EllipseGeometry(new Point(s * 0.38, s * 0.46), s * 0.10, s * 0.07);
            dc.DrawGeometry(new SolidColorBrush(Color.FromArgb(90, 255, 255, 255)), null, gloss);
        }

        var rtb = new RenderTargetBitmap(size, size, 96, 96, PixelFormats.Pbgra32);
        rtb.Render(visual);

        var encoder = new PngBitmapEncoder();
        encoder.Frames.Add(BitmapFrame.Create(rtb));
        using var ms = new MemoryStream();
        encoder.Save(ms);
        return ms.ToArray();
    }

    private static void DrawLeaf(DrawingContext dc, Point center, double rx, double ry, double angleDeg)
    {
        var leaf = new EllipseGeometry(center, rx, ry);
        leaf.Transform = new RotateTransform(angleDeg, center.X, center.Y);
        dc.DrawGeometry(new SolidColorBrush(Leaf), null, leaf);
    }

    /// <summary>组装 ICO 容器：ICONDIR + ICONDIRENTRY[] + PNG 数据。</summary>
    private static byte[] BuildIco(int[] sizes, byte[][] pngs)
    {
        using var ms = new MemoryStream();
        using var w = new BinaryWriter(ms);
        w.Write((ushort)0);                 // reserved
        w.Write((ushort)1);                 // type = 1 (icon)
        w.Write((ushort)sizes.Length);      // count

        int offset = 6 + 16 * sizes.Length;
        for (int i = 0; i < sizes.Length; i++)
        {
            byte dim = (byte)(sizes[i] >= 256 ? 0 : sizes[i]);
            w.Write(dim);                    // width  (0 = 256)
            w.Write(dim);                    // height (0 = 256)
            w.Write((byte)0);                // color count
            w.Write((byte)0);                // reserved
            w.Write((ushort)1);              // color planes
            w.Write((ushort)32);             // bits per pixel
            w.Write(pngs[i].Length);         // bytes in resource
            w.Write(offset);                 // image offset
            offset += pngs[i].Length;
        }

        foreach (byte[] png in pngs)
        {
            w.Write(png);
        }

        w.Flush();
        return ms.ToArray();
    }
}
