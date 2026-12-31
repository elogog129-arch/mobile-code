class MobileCodeError(Exception):
    """Base error for expected CLI failures."""


class ConfigurationError(MobileCodeError):
    pass


class ProviderError(MobileCodeError):
    def __init__(self, message: str, status: int | None = None):
        super().__init__(message)
        self.status = status


class ToolError(MobileCodeError):
    pass


class ApprovalDenied(ToolError):
    pass
