using System.Diagnostics;
using System.IO;
using System.IO.Pipes;
using System.Windows;

namespace Workbench.Desktop;

internal static class Program
{
    [STAThread]
    private static void Main(string[] args)
    {
        Guid route = args is ["--workspace", var id] && Guid.TryParseExact(id, "D", out Guid parsed) ? parsed : Guid.Empty;
        using var current = Process.GetCurrentProcess();
        string name = $"OpenWorkbench.Desktop.{current.SessionId}";
        using var instance = new Mutex(true, $@"Local\{name}", out bool created);
        if (!created)
        {
            try
            {
                using var client = new NamedPipeClientStream(".", name, PipeDirection.Out, PipeOptions.CurrentUserOnly);
                client.Connect(1_000);
                client.Write(route.ToByteArray());
            }
            catch (Exception error) when (error is IOException or TimeoutException or UnauthorizedAccessException)
            {
                MessageBox.Show("工作台正在运行。请从任务栏打开。", "开放工作台");
            }
            return;
        }

        using var shutdown = new CancellationTokenSource();
        var app = new Application { ShutdownMode = ShutdownMode.OnExplicitShutdown };
        using var coordinator = new AppCoordinator(app);
        app.Startup += async (_, _) => await coordinator.StartAsync(route);
        app.Exit += (_, _) => shutdown.Cancel();
        _ = ListenAsync(name, workspace => app.Dispatcher.InvokeAsync(() => _ = coordinator.RouteAsync(workspace)), shutdown.Token);
        app.Run();
    }

    private static async Task ListenAsync(string name, Action<Guid> receive, CancellationToken cancellation)
    {
        while (!cancellation.IsCancellationRequested)
        {
            try
            {
                using var pipe = new NamedPipeServerStream(name, PipeDirection.In, 1, PipeTransmissionMode.Byte,
                    PipeOptions.Asynchronous | PipeOptions.CurrentUserOnly);
                await pipe.WaitForConnectionAsync(cancellation).ConfigureAwait(false);
                using var deadline = CancellationTokenSource.CreateLinkedTokenSource(cancellation);
                deadline.CancelAfter(TimeSpan.FromSeconds(2));
                var bytes = new byte[16];
                await pipe.ReadExactlyAsync(bytes, deadline.Token).ConfigureAwait(false);
                receive(new Guid(bytes));
            }
            catch (OperationCanceledException) when (cancellation.IsCancellationRequested)
            {
                return;
            }
            catch (Exception error) when (error is IOException or OperationCanceledException)
            {
                await Task.Delay(100).ConfigureAwait(false);
            }
        }
    }
}
