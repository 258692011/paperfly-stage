using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Data;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using Workbench.Windows;

namespace Workbench.Desktop;

internal static class WorkspacePanelControls
{
    private static readonly Brush Hover = Brush(0x344157);
    private static readonly Brush AccentHover = Brush(0xC8D9FF);
    private static readonly Brush AccentInk = Brush(0x152449);

    private static readonly ControlTemplate ButtonTemplate = BuildButtonTemplate();

    public static Button Button(string label, RoutedEventHandler click, bool accent = false)
    {
        Button button = Button(label, accent);
        button.Click += click;
        return button;
    }

    public static Button Button(string label, bool accent = false)
    {
        var button = new Button
        {
            Content = label,
            Template = ButtonTemplate,
            Padding = new Thickness(12, 7, 12, 7),
            MinHeight = 36,
            Background = accent ? RailTheme.Accent : RailTheme.Panel,
            Foreground = accent ? AccentInk : RailTheme.Text,
            BorderBrush = accent ? RailTheme.Accent : RailTheme.Edge,
            BorderThickness = new Thickness(1),
            HorizontalContentAlignment = HorizontalAlignment.Center,
            VerticalContentAlignment = VerticalAlignment.Center
        };
        button.Tag = accent ? AccentHover : Hover;
        return button;
    }

    public static TextBlock Heading(string text, double size = 20)
    {
        TextBlock label = RailTheme.Label(text, size);
        label.FontWeight = FontWeights.SemiBold;
        return label;
    }

    public static TextBlock Status()
    {
        TextBlock label = RailTheme.Label(string.Empty, 13, RailTheme.Muted);
        label.TextWrapping = TextWrapping.Wrap;
        AutomationProperties.SetLiveSetting(label, AutomationLiveSetting.Polite);
        return label;
    }

    public static ListBox List(string label, string memberPath, SelectionMode mode = SelectionMode.Single)
    {
        var list = new ListBox
        {
            Background = RailTheme.Panel,
            Foreground = RailTheme.Text,
            BorderBrush = RailTheme.Edge,
            DisplayMemberPath = memberPath,
            Padding = new Thickness(4),
            SelectionMode = mode
        };
        ScrollViewer.SetHorizontalScrollBarVisibility(list, ScrollBarVisibility.Disabled);
        AutomationProperties.SetName(list, label);
        return list;
    }

    public static TextBox TextBox(string label, string text = "")
    {
        var field = new TextBox
        {
            Text = text,
            Padding = new Thickness(8, 6, 8, 6),
            MinHeight = 34,
            Background = RailTheme.Panel,
            Foreground = RailTheme.Text,
            BorderBrush = RailTheme.Edge,
            CaretBrush = RailTheme.Text
        };
        AutomationProperties.SetName(field, label);
        return field;
    }

    public static ComboBox Combo(string label, IEnumerable<string> choices, int index = 0)
    {
        var combo = new ComboBox
        {
            ItemsSource = choices.ToArray(),
            SelectedIndex = index,
            Padding = new Thickness(8, 6, 8, 6),
            MinHeight = 34
        };
        AutomationProperties.SetName(combo, label);
        return combo;
    }

    public static Window Dialog(Window owner, string title, double width, double height)
    {
        var dialog = new Window
        {
            Owner = owner,
            Title = title,
            Width = width,
            Height = height,
            MinWidth = 480,
            MinHeight = Math.Min(345, height),
            WindowStartupLocation = WindowStartupLocation.CenterOwner,
            ResizeMode = ResizeMode.CanResize,
            ShowInTaskbar = false,
            Background = RailTheme.Background,
            Foreground = RailTheme.Text,
            FontSize = 14
        };
        FitToMonitor(dialog, new WindowInteropHelper(owner).Handle);
        return dialog;
    }

    public static void FitToMonitor(Window window, nint anchor)
    {
        if (anchor == 0 || !WindowSystem.TryGetDialogMonitor(anchor, out MonitorInfo monitor))
            return;

        double maxWidth = Math.Max(80, monitor.WorkArea.Width * 96.0 / monitor.Dpi - 24);
        double maxHeight = Math.Max(80, monitor.WorkArea.Height * 96.0 / monitor.Dpi - 24);
        window.MinWidth = Math.Min(window.MinWidth, maxWidth);
        window.MinHeight = Math.Min(window.MinHeight, maxHeight);
        window.MaxWidth = maxWidth;
        window.MaxHeight = maxHeight;
        window.Width = Math.Min(window.Width, maxWidth);
        window.Height = Math.Min(window.Height, maxHeight);
    }

    public static void AddRight(StackPanel row, Control control)
    {
        if (row.Children.Count != 0)
            control.Margin = new Thickness(8, 0, 0, 0);
        row.Children.Add(control);
    }

    public static void UseIcons<T>(ListBox list, Func<T, CancellationToken, ValueTask<WindowIcon?>> load,
        CancellationToken cancellation) where T : class
    {
        var cache = new Dictionary<T, Task<ImageSource?>>();
        var requests = new SemaphoreSlim(3, 3);
        var row = new FrameworkElementFactory(typeof(DockPanel));
        var icon = new FrameworkElementFactory(typeof(Image));
        icon.SetValue(FrameworkElement.WidthProperty, 20.0);
        icon.SetValue(FrameworkElement.HeightProperty, 20.0);
        icon.SetValue(FrameworkElement.MarginProperty, new Thickness(0, 0, 8, 0));
        icon.SetValue(Image.StretchProperty, Stretch.Uniform);
        icon.SetValue(DockPanel.DockProperty, Dock.Left);
        icon.AddHandler(FrameworkElement.LoadedEvent, new RoutedEventHandler(async (sender, _) =>
        {
            if (sender is not Image image || image.DataContext is not T item || cancellation.IsCancellationRequested)
                return;

            if (!cache.TryGetValue(item, out Task<ImageSource?>? pending))
            {
                pending = LoadIcon(item);
                cache.Add(item, pending);
            }
            ImageSource? bitmap = await pending;
            if (!cancellation.IsCancellationRequested && ReferenceEquals(image.DataContext, item))
                image.Source = bitmap;
        }));
        row.AppendChild(icon);

        var label = new FrameworkElementFactory(typeof(TextBlock));
        label.SetBinding(TextBlock.TextProperty, new Binding("Caption"));
        label.SetValue(TextBlock.TextTrimmingProperty, TextTrimming.CharacterEllipsis);
        label.SetValue(FrameworkElement.VerticalAlignmentProperty, VerticalAlignment.Center);
        row.AppendChild(label);
        list.DisplayMemberPath = string.Empty;
        list.ItemTemplate = new DataTemplate { VisualTree = row };

        async Task<ImageSource?> LoadIcon(T item)
        {
            try
            {
                await Dispatcher.Yield(DispatcherPriority.Background);
                await requests.WaitAsync(cancellation);
                try
                {
                    using WindowIcon? handle = await load(item, cancellation);
                    if (handle is null || cancellation.IsCancellationRequested)
                        return null;
                    BitmapSource bitmap = Imaging.CreateBitmapSourceFromHIcon(handle.DangerousGetHandle(),
                        Int32Rect.Empty, BitmapSizeOptions.FromEmptyOptions());
                    bitmap.Freeze();
                    return bitmap;
                }
                finally
                {
                    requests.Release();
                }
            }
            catch (Exception error) when (error is OperationCanceledException or ArgumentException
                or System.Runtime.InteropServices.ExternalException or System.IO.IOException)
            {
                return null;
            }
        }
    }

    private static Brush Brush(int rgb)
    {
        var brush = new SolidColorBrush(Color.FromRgb((byte)(rgb >> 16), (byte)(rgb >> 8), (byte)rgb));
        brush.Freeze();
        return brush;
    }

    private static ControlTemplate BuildButtonTemplate()
    {
        var border = new FrameworkElementFactory(typeof(Border), "Surface");
        border.SetValue(Border.CornerRadiusProperty, new CornerRadius(7));
        border.SetValue(Border.BackgroundProperty, new TemplateBindingExtension(Control.BackgroundProperty));
        border.SetValue(Border.BorderBrushProperty, new TemplateBindingExtension(Control.BorderBrushProperty));
        border.SetValue(Border.BorderThicknessProperty, new TemplateBindingExtension(Control.BorderThicknessProperty));
        border.SetValue(Border.PaddingProperty, new TemplateBindingExtension(Control.PaddingProperty));

        var content = new FrameworkElementFactory(typeof(ContentPresenter));
        content.SetValue(ContentPresenter.RecognizesAccessKeyProperty, true);
        content.SetValue(FrameworkElement.HorizontalAlignmentProperty,
            new TemplateBindingExtension(Control.HorizontalContentAlignmentProperty));
        content.SetValue(FrameworkElement.VerticalAlignmentProperty,
            new TemplateBindingExtension(Control.VerticalContentAlignmentProperty));
        border.AppendChild(content);

        var template = new ControlTemplate(typeof(Button)) { VisualTree = border };
        var hover = new Trigger { Property = UIElement.IsMouseOverProperty, Value = true };
        hover.Setters.Add(new Setter(Border.BackgroundProperty,
            new System.Windows.Data.Binding { RelativeSource = System.Windows.Data.RelativeSource.TemplatedParent, Path = new PropertyPath(FrameworkElement.TagProperty) }, "Surface"));
        template.Triggers.Add(hover);

        var keyboard = new Trigger { Property = UIElement.IsKeyboardFocusedProperty, Value = true };
        keyboard.Setters.Add(new Setter(Border.BorderBrushProperty, RailTheme.Accent, "Surface"));
        template.Triggers.Add(keyboard);

        var pressed = new Trigger { Property = ButtonBase.IsPressedProperty, Value = true };
        pressed.Setters.Add(new Setter(UIElement.OpacityProperty, 0.78, "Surface"));
        template.Triggers.Add(pressed);

        var disabled = new Trigger { Property = UIElement.IsEnabledProperty, Value = false };
        disabled.Setters.Add(new Setter(UIElement.OpacityProperty, 0.48, "Surface"));
        template.Triggers.Add(disabled);
        return template;
    }
}
