# Stock package payloads

The module template intentionally contains no Microsoft or Google APKs. Extract
the packages from a device or ROM image on which Link to Windows screen
mirroring works, then arrange them as follows:

```text
payloads/
|-- LinkToWindows.apk
|-- DeviceIntegrationService.apk
|-- CrossDeviceServiceBroker.apk
`-- CrossDeviceServices/
    |-- base.apk
    `-- split_config.*.apk
```

Expected Android package names:

| File | Package |
| --- | --- |
| `LinkToWindows.apk` | `com.microsoft.appmanager` |
| `DeviceIntegrationService.apk` | `com.microsoft.deviceintegrationservice` |
| `CrossDeviceServiceBroker.apk` | `com.microsoftsdk.crossdeviceservicebroker` |
| `CrossDeviceServices/base.apk` | `com.google.ambient.streaming` |

Keep every split from the same installed package. Do not mix base and split
APKs from different releases or devices.

Build the populated module with:

```powershell
.\scripts\prepare-module.ps1 -PayloadRoot .\payloads
```

The resulting flashable ZIP is written under `out/` and remains ignored by
Git. You are responsible for obtaining and using the stock packages under
their applicable licenses.
