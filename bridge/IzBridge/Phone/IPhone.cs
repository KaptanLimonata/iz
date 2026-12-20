using System.Text.Json;

namespace IzBridge.Phone;

/// <summary>The phone as the bridge sees it: the provider's read and write paths (<see cref="ProviderContract"/>).</summary>
public interface IPhone
{
    bool IsConnected();
    /// <exception cref="PhoneUnavailableException">not connected, or the call failed</exception>
    string Read(string path);
    /// <exception cref="PhoneUnavailableException">not connected, or the call failed</exception>
    void Write(string path, string payload);
}

/// <summary>Contract-level calls on top of <see cref="IPhone"/>.</summary>
public sealed class PhoneClient(IPhone phone)
{
    public IPhone Phone => phone;
    public bool IsConnected() => phone.IsConnected();

    /// <summary>Writes the request, then reads its stored outcome. A lost answer throws; resending the same id is safe.</summary>
    public WriteResult Apply(WriteRequest r)
    {
        phone.Write(ProviderContract.Apply, JsonSerializer.Serialize(r, ProviderContract.Json));
        var text = phone.Read(ProviderContract.Result(r.RequestId));
        return JsonSerializer.Deserialize<WriteResult>(text, ProviderContract.Json)
               ?? throw new PhoneUnavailableException("empty result");
    }
}
