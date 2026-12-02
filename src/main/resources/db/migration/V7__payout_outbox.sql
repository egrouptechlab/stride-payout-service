USE [payout];
GO
  SET ANSI_NULLS ON;
  SET QUOTED_IDENTIFIER ON;
  SET ANSI_PADDING ON;
  SET ANSI_WARNINGS ON;
  SET CONCAT_NULL_YIELDS_NULL ON;
  SET ARITHABORT ON;
  SET NUMERIC_ROUNDABORT OFF;
GO
  IF OBJECT_ID(N'dbo.payout_outbox_event', N'U') IS NULL
BEGIN
CREATE TABLE dbo.payout_outbox_event (
                                         id bigint IDENTITY(1,1) NOT NULL CONSTRAINT pk_payout_outbox_event PRIMARY KEY,
                                         event_id nvarchar(36) NOT NULL,
                                         event_type nvarchar(80) NOT NULL,
                                         business_key nvarchar(120) NOT NULL,
                                         payload nvarchar(max) NOT NULL,
                                         created_at datetime2(3) NOT NULL CONSTRAINT df_payout_outbox_created DEFAULT SYSUTCDATETIME(),
                                         published_at datetime2(3) NULL,
                                         attempt_count int NOT NULL CONSTRAINT df_payout_outbox_attempts DEFAULT (0),
                                         last_error nvarchar(500) NULL,
                                         CONSTRAINT uq_payout_outbox_event_id UNIQUE (event_id),
                                         CONSTRAINT uq_payout_outbox_business UNIQUE (event_type, business_key),
                                         CONSTRAINT ck_payout_outbox_json CHECK (ISJSON(payload) = 1),
                                         CONSTRAINT ck_payout_outbox_attempts CHECK (attempt_count >= 0)
);
CREATE INDEX ix_payout_outbox_pending ON dbo.payout_outbox_event (published_at, id);
END;
GO
  IF COL_LENGTH(N'dbo.payout_outbox_event', N'next_attempt_at') IS NULL
ALTER TABLE dbo.payout_outbox_event ADD next_attempt_at datetime2(3) NULL;
GO