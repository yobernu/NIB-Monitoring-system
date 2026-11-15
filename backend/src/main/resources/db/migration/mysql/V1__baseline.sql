-- =====================================================================================
-- V1 — baseline schema (NiB Monitor 1.x, as created by Hibernate before Flyway).
--
-- Databases created before Flyway was introduced are BASELINED at version 1
-- (spring.flyway.baseline-on-migrate=true): this script is skipped for them and only
-- V2+ run. On an empty schema this script creates everything from scratch.
--
-- Never edit an applied migration; add a new V<n>__*.sql instead (and its H2 mirror in
-- src/test/resources/db/migration/h2 — MigrationParityTest enforces that).
-- =====================================================================================

create table alerts (acknowledged bit not null, email_dispatched bit not null, acknowledged_at datetime(6), created_at datetime(6) not null, id bigint not null auto_increment, incident_id bigint, log_entry_id bigint, acknowledged_by varchar(50), server_name varchar(100) not null, service_name varchar(100), transaction_id varchar(100), rule_key varchar(150), title varchar(150) not null, description TEXT not null, dispatch_error varchar(255), severity enum ('CRITICAL','HIGH','LOW','MEDIUM') not null, primary key (id)) engine=InnoDB default charset=utf8mb4;
create table incidents (occurrence_count integer not null, alert_id bigint, created_at datetime(6) not null, first_seen_at datetime(6) not null, id bigint not null auto_increment, last_seen_at datetime(6) not null, resolved_at datetime(6), updated_at datetime(6), severity varchar(32) not null, status varchar(32) not null, assigned_to varchar(64), resolved_by varchar(64), server_name varchar(100) not null, service_name varchar(100) not null, transaction_id varchar(100), investigation_notes TEXT, summary TEXT, title varchar(255), primary key (id)) engine=InnoDB default charset=utf8mb4;
create table logs (amount decimal(18,2), hop_sequence integer, is_online bit not null, created_at datetime(6) not null, id bigint not null auto_increment, timestamp datetime(6) not null, currency varchar(10), response_code varchar(20), phone_number varchar(30), server_ip varchar(45), account_number varchar(50), channel varchar(50), creditor_account varchar(50), execution_status varchar(50), receiver_bank varchar(50), sender_bank varchar(50), ips_message_id varchar(100), server_name varchar(100) not null, service_name varchar(100) not null, transaction_id varchar(100), creditor_name varchar(150), debtor_name varchar(150), exception_details TEXT, message TEXT not null, raw_log TEXT, remarks varchar(255), log_level enum ('CRITICAL','ERROR','INFO','WARN') not null, primary key (id)) engine=InnoDB default charset=utf8mb4;
create table permissions (id bigint not null auto_increment, name varchar(100) not null, description varchar(255), primary key (id)) engine=InnoDB default charset=utf8mb4;
create table pii_audit_logs (id bigint not null auto_increment, record_id bigint, timestamp datetime(6) not null, client_ip varchar(45), action varchar(50) not null, operator_username varchar(50) not null, resource_type varchar(50) not null, masked_data varchar(150) not null, justification varchar(255), primary key (id)) engine=InnoDB default charset=utf8mb4;
create table role_permissions (permission_id bigint not null, role_id bigint not null, primary key (permission_id, role_id)) engine=InnoDB default charset=utf8mb4;
create table roles (id bigint not null auto_increment, name varchar(50) not null, description varchar(255), primary key (id)) engine=InnoDB default charset=utf8mb4;
create table servers (cpu_percent float(53), disk_percent float(53), memory_percent float(53), created_at datetime(6) not null, error_log_count bigint, id bigint not null auto_increment, last_heartbeat datetime(6), metrics_updated_at datetime(6), total_log_count bigint, updated_at datetime(6), status varchar(30) not null, ip_address varchar(45) not null, environment varchar(50) not null, log_format varchar(50) not null, server_type varchar(50) not null, name varchar(100) not null, display_name varchar(150) not null, description varchar(255), primary key (id)) engine=InnoDB default charset=utf8mb4;
create table system_configs (is_secret bit not null, id bigint not null auto_increment, updated_at datetime(6) not null, updated_by varchar(50), config_key varchar(100) not null, description varchar(255), encrypted_value TEXT not null, primary key (id)) engine=InnoDB default charset=utf8mb4;
create table transaction_hops (hop_order integer not null, id bigint not null auto_increment, latency_ms bigint, log_entry_id bigint, request_timestamp datetime(6) not null, response_timestamp datetime(6), trace_id bigint not null, status varchar(30) not null, server_name varchar(100) not null, service_name varchar(100) not null, error_message varchar(500), primary key (id)) engine=InnoDB default charset=utf8mb4;
create table transaction_traces (amount decimal(18,2), hop_count integer, created_at datetime(6) not null, end_time datetime(6), id bigint not null auto_increment, start_time datetime(6) not null, total_latency_ms bigint, currency varchar(10), phone_number varchar(30), status varchar(30) not null, channel varchar(50), destination_account varchar(50), execution_status varchar(50), receiver_bank varchar(50), sender_bank varchar(50), source_account varchar(50), ips_message_id varchar(100), transaction_id varchar(100) not null, creditor_name varchar(150), debtor_name varchar(150), failure_reason varchar(500), remarks varchar(255), primary key (id)) engine=InnoDB default charset=utf8mb4;
create table user_roles (role_id bigint not null, user_id bigint not null, primary key (role_id, user_id)) engine=InnoDB default charset=utf8mb4;
create table users (enabled bit not null, password_change_required bit, created_at datetime(6) not null, credentials_updated_at datetime(6), deleted_at datetime(6), id bigint not null auto_increment, last_login_at datetime(6), username varchar(50) not null, department varchar(100), email varchar(100) not null, full_name varchar(100) not null, password varchar(128) not null, primary key (id)) engine=InnoDB default charset=utf8mb4;
create index idx_alert_severity on alerts (severity);
create index idx_alert_created_at on alerts (created_at);
create index idx_alert_server on alerts (server_name);
create index idx_alert_rule_key on alerts (rule_key);
create index idx_incident_status on incidents (status);
create index idx_incident_severity on incidents (severity);
create index idx_incident_server on incidents (server_name);
create index idx_incident_created_at on incidents (created_at);
create index idx_log_timestamp on logs (timestamp);
create index idx_log_level on logs (log_level);
create index idx_log_server on logs (server_name);
create index idx_log_service on logs (service_name);
create index idx_log_tx_id on logs (transaction_id);
create index idx_log_is_online on logs (is_online);
alter table permissions add constraint idx_permission_name unique (name);
create index idx_pii_audit_user on pii_audit_logs (operator_username);
create index idx_pii_audit_timestamp on pii_audit_logs (timestamp);
alter table roles add constraint idx_role_name unique (name);
create index idx_server_name on servers (name);
create index idx_server_status on servers (status);
alter table servers add constraint UKpfl9ik2kpxl5wvac40qf3ebbo unique (name);
alter table system_configs add constraint idx_config_key unique (config_key);
create index idx_hop_trace_id on transaction_hops (trace_id);
create index idx_hop_server on transaction_hops (server_name);
create index idx_tx_trace_status on transaction_traces (status);
create index idx_tx_trace_start_time on transaction_traces (start_time);
alter table transaction_traces add constraint idx_tx_trace_id unique (transaction_id);
create index idx_user_email on users (email);
alter table users add constraint idx_user_username unique (username);
alter table role_permissions add constraint FKegdk29eiy7mdtefy5c7eirr6e foreign key (permission_id) references permissions (id);
alter table role_permissions add constraint FKn5fotdgk8d1xvo8nav9uv3muc foreign key (role_id) references roles (id);
alter table transaction_hops add constraint FK7o6ewvv3wpsoj99o97sfnc79i foreign key (trace_id) references transaction_traces (id);
alter table user_roles add constraint FKh8ciramu9cc9q3qcqiv4ue8a6 foreign key (role_id) references roles (id);
alter table user_roles add constraint FKhfh9dx7w3ubf1co1vdev94g3f foreign key (user_id) references users (id);
