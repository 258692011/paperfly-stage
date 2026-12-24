using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;

namespace Workbench.Desktop;

internal static class RailTheme
{
    public static readonly Brush Background = ColorBrush(0x171A21);
    public static readonly Brush Panel = ColorBrush(0x232833);
    public static readonly Brush Edge = ColorBrush(0x3D4656);
    public static readonly Brush Text = ColorBrush(0xF0F3F9);
    public static readonly Brush Muted = ColorBrush(0xB8C3D5);
    public static readonly Brush Accent = ColorBrush(0xADC9FF);

    public static TextBlock Label(string value, double size = 13, Brush? foreground = null) => new()
    {
        Text = value,
        FontSize = size,
        Foreground = foreground ?? Text,
        TextTrimming = TextTrimming.CharacterEllipsis
    };

    public static Button Button(string label, RoutedEventHandler click)
    {
        var button = new Button
        {
            Content = label,
            Padding = new Thickness(9, 6, 9, 6),
            MinHeight = 30,
            Background = Panel,
            Foreground = Text,
            BorderBrush = Edge
        };
        button.Click += click;
        return button;
    }

    private static Brush ColorBrush(int rgb)
    {
        var brush = new SolidColorBrush(Color.FromRgb((byte)(rgb >> 16), (byte)(rgb >> 8), (byte)rgb));
        brush.Freeze();
        return brush;
    }
}
