--
-- PostgreSQL database dump
--

-- Dumped from database version 18.3
-- Dumped by pg_dump version 18.3

-- Started on 2026-12-11 23:34:59

SET statement_timeout = 0;
SET lock_timeout = 0;
SET idle_in_transaction_session_timeout = 0;
SET transaction_timeout = 0;
SET client_encoding = 'UTF8';
SET standard_conforming_strings = on;
SELECT pg_catalog.set_config('search_path', '', false);
SET check_function_bodies = false;
SET xmloption = content;
SET client_min_messages = warning;
SET row_security = off;

SET default_tablespace = '';

SET default_table_access_method = heap;

--
-- TOC entry 225 (class 1259 OID 18146)
-- Name: partida_jugadores; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.partida_jugadores (
    id_partida integer NOT NULL,
    id_usuario integer NOT NULL,
    puntaje integer DEFAULT 0 NOT NULL,
    resultado character varying(15) DEFAULT 'PENDIENTE'::character varying NOT NULL,
    CONSTRAINT partida_jugadores_puntaje_check CHECK ((puntaje >= 0)),
    CONSTRAINT partida_jugadores_resultado_check CHECK (((resultado)::text = ANY ((ARRAY['PENDIENTE'::character varying, 'GANADOR'::character varying, 'PERDEDOR'::character varying, 'EMPATE'::character varying])::text[])))
);


--
-- TOC entry 224 (class 1259 OID 18119)
-- Name: partidas; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.partidas (
    id_partida integer NOT NULL,
    codigo_sala character varying(20) NOT NULL,
    id_torneo integer,
    ronda integer DEFAULT 1 NOT NULL,
    estado character varying(15) DEFAULT 'ESPERANDO'::character varying NOT NULL,
    id_ganador integer,
    motivo_fin character varying(15),
    fecha_inicio timestamp without time zone,
    fecha_fin timestamp without time zone,
    CONSTRAINT partidas_estado_check CHECK (((estado)::text = ANY ((ARRAY['ESPERANDO'::character varying, 'EN_CURSO'::character varying, 'FINALIZADA'::character varying])::text[]))),
    CONSTRAINT partidas_motivo_fin_check CHECK (((motivo_fin)::text = ANY ((ARRAY['VICTORIA'::character varying, 'DESCONEXION'::character varying])::text[]))),
    CONSTRAINT partidas_ronda_check CHECK ((ronda >= 1))
);


--
-- TOC entry 223 (class 1259 OID 18118)
-- Name: partidas_id_partida_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.partidas_id_partida_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- TOC entry 5077 (class 0 OID 0)
-- Dependencies: 223
-- Name: partidas_id_partida_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.partidas_id_partida_seq OWNED BY public.partidas.id_partida;


--
-- TOC entry 222 (class 1259 OID 18090)
-- Name: torneos; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.torneos (
    id_torneo integer NOT NULL,
    nombre character varying(80) NOT NULL,
    tipo_juego character varying(20) DEFAULT 'DAMAS'::character varying NOT NULL,
    num_jugadores integer NOT NULL,
    estado character varying(15) DEFAULT 'EN_CURSO'::character varying NOT NULL,
    id_admin integer,
    id_campeon integer,
    fecha_creacion timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    fecha_fin timestamp without time zone,
    CONSTRAINT torneos_estado_check CHECK (((estado)::text = ANY ((ARRAY['ABIERTO'::character varying, 'EN_CURSO'::character varying, 'FINALIZADO'::character varying, 'CANCELADO'::character varying])::text[]))),
    CONSTRAINT torneos_num_jugadores_check CHECK ((num_jugadores >= 2)),
    CONSTRAINT torneos_tipo_juego_check CHECK (((tipo_juego)::text = ANY ((ARRAY['DAMAS'::character varying, 'AJEDREZ'::character varying])::text[])))
);


--
-- TOC entry 221 (class 1259 OID 18089)
-- Name: torneos_id_torneo_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.torneos_id_torneo_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- TOC entry 5078 (class 0 OID 0)
-- Dependencies: 221
-- Name: torneos_id_torneo_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.torneos_id_torneo_seq OWNED BY public.torneos.id_torneo;


--
-- TOC entry 220 (class 1259 OID 18071)
-- Name: usuarios; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.usuarios (
    id_usuario integer NOT NULL,
    username character varying(30) NOT NULL,
    password_hash character varying(255) NOT NULL,
    rol character varying(10) DEFAULT 'JUGADOR'::character varying NOT NULL,
    en_linea boolean DEFAULT false NOT NULL,
    fecha_registro timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT usuarios_rol_check CHECK (((rol)::text = ANY ((ARRAY['JUGADOR'::character varying, 'ADMIN'::character varying])::text[])))
);


--
-- TOC entry 219 (class 1259 OID 18070)
-- Name: usuarios_id_usuario_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.usuarios_id_usuario_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- TOC entry 5079 (class 0 OID 0)
-- Dependencies: 219
-- Name: usuarios_id_usuario_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.usuarios_id_usuario_seq OWNED BY public.usuarios.id_usuario;


--
-- TOC entry 226 (class 1259 OID 18172)
-- Name: vista_estadisticas_jugadores; Type: VIEW; Schema: public; Owner: -
--

CREATE VIEW public.vista_estadisticas_jugadores AS
 SELECT u.id_usuario,
    u.username,
    count(pj.id_partida) FILTER (WHERE ((p.estado)::text = 'FINALIZADA'::text)) AS partidas_jugadas,
    count(pj.id_partida) FILTER (WHERE ((pj.resultado)::text = 'GANADOR'::text)) AS victorias,
    count(pj.id_partida) FILTER (WHERE ((pj.resultado)::text = 'PERDEDOR'::text)) AS derrotas,
    COALESCE(sum(pj.puntaje), (0)::bigint) AS puntos_totales,
    ( SELECT count(*) AS count
           FROM public.torneos t
          WHERE (t.id_campeon = u.id_usuario)) AS torneos_ganados
   FROM ((public.usuarios u
     LEFT JOIN public.partida_jugadores pj ON ((pj.id_usuario = u.id_usuario)))
     LEFT JOIN public.partidas p ON ((p.id_partida = pj.id_partida)))
  WHERE ((u.rol)::text = 'JUGADOR'::text)
  GROUP BY u.id_usuario, u.username;


--
-- TOC entry 4882 (class 2604 OID 18122)
-- Name: partidas id_partida; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.partidas ALTER COLUMN id_partida SET DEFAULT nextval('public.partidas_id_partida_seq'::regclass);


--
-- TOC entry 4878 (class 2604 OID 18093)
-- Name: torneos id_torneo; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.torneos ALTER COLUMN id_torneo SET DEFAULT nextval('public.torneos_id_torneo_seq'::regclass);


--
-- TOC entry 4874 (class 2604 OID 18074)
-- Name: usuarios id_usuario; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.usuarios ALTER COLUMN id_usuario SET DEFAULT nextval('public.usuarios_id_usuario_seq'::regclass);


--
-- TOC entry 5071 (class 0 OID 18146)
-- Dependencies: 225
-- Data for Name: partida_jugadores; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.partida_jugadores (id_partida, id_usuario, puntaje, resultado) FROM stdin;
1	3	1	GANADOR
1	2	0	PERDEDOR
2	1	1	GANADOR
2	3	0	PERDEDOR
3	1	1	GANADOR
3	3	0	PERDEDOR
4	1	1	GANADOR
4	3	0	PERDEDOR
5	3	1	GANADOR
5	1	0	PERDEDOR
6	1	1	GANADOR
6	3	0	PERDEDOR
7	1	1	GANADOR
7	3	0	PERDEDOR
8	1	1	GANADOR
8	3	0	PERDEDOR
9	1	1	GANADOR
9	3	0	PERDEDOR
10	1	1	GANADOR
10	3	0	PERDEDOR
11	1	1	GANADOR
11	3	0	PERDEDOR
12	1	1	GANADOR
12	3	0	PERDEDOR
\.


--
-- TOC entry 5070 (class 0 OID 18119)
-- Dependencies: 224
-- Data for Name: partidas; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.partidas (id_partida, codigo_sala, id_torneo, ronda, estado, id_ganador, motivo_fin, fecha_inicio, fecha_fin) FROM stdin;
1	T1-R1-1	1	1	FINALIZADA	3	VICTORIA	2026-12-10 01:06:02.866101	2026-12-10 01:06:53.398899
2	T2-R1-1	2	1	FINALIZADA	1	VICTORIA	2026-12-10 01:09:17.075801	2026-12-10 01:09:32.267954
3	T3-R1-1	3	1	FINALIZADA	1	VICTORIA	2026-12-10 14:34:14.663286	2026-12-10 14:35:01.953616
4	T4-R1-1	4	1	FINALIZADA	1	VICTORIA	2026-12-10 14:46:11.970711	2026-12-10 14:46:15.202981
5	T5-R1-1	5	1	FINALIZADA	3	VICTORIA	2026-12-10 16:49:36.433315	2026-12-10 16:53:57.196192
6	T6-R1-1	6	1	FINALIZADA	1	VICTORIA	2026-12-10 22:32:05.183248	2026-12-10 22:33:56.948671
7	T7-R1-1	7	1	FINALIZADA	1	VICTORIA	2026-12-10 22:34:51.052585	2026-12-10 22:41:38.584241
8	T8-R1-1	8	1	FINALIZADA	1	VICTORIA	2026-12-10 22:42:25.699011	2026-12-10 22:42:27.364982
9	T9-R1-1	9	1	FINALIZADA	1	VICTORIA	2026-12-10 22:42:33.579633	2026-12-10 22:42:43.500194
10	T10-R1-1	10	1	FINALIZADA	1	VICTORIA	2026-12-11 13:01:07.560648	2026-12-11 13:01:20.427219
11	T11-R1-1	11	1	FINALIZADA	1	VICTORIA	2026-12-11 22:42:49.842609	2026-12-11 22:43:17.480634
12	T12-R1-1	12	1	FINALIZADA	1	VICTORIA	2026-12-11 23:29:46.074044	2026-12-11 23:30:15.358616
\.


--
-- TOC entry 5068 (class 0 OID 18090)
-- Dependencies: 222
-- Data for Name: torneos; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.torneos (id_torneo, nombre, tipo_juego, num_jugadores, estado, id_admin, id_campeon, fecha_creacion, fecha_fin) FROM stdin;
1	Torneo de Ajedrez 10/12/2026 01:06	AJEDREZ	2	FINALIZADO	\N	3	2026-12-10 01:06:02.782447	2026-12-10 01:06:53.575816
2	Torneo de Damas 10/12/2026 01:09	DAMAS	2	FINALIZADO	\N	1	2026-12-10 01:09:16.869432	2026-12-10 01:09:32.364086
3	Torneo de Ajedrez 10/12/2026 14:34	AJEDREZ	2	FINALIZADO	\N	1	2026-12-10 14:34:14.585682	2026-12-10 14:35:02.054477
4	Torneo de Damas 10/12/2026 14:46	DAMAS	2	FINALIZADO	\N	1	2026-12-10 14:46:11.862941	2026-12-10 14:46:15.287608
5	Torneo de Ajedrez 10/12/2026 16:49	AJEDREZ	2	FINALIZADO	\N	3	2026-12-10 16:49:36.254248	2026-12-10 16:53:57.401579
6	Torneo de Damas 10/12/2026 22:32	DAMAS	2	FINALIZADO	\N	1	2026-12-10 22:32:05.079516	2026-12-10 22:33:57.162666
7	Torneo de Ajedrez 10/12/2026 22:34	AJEDREZ	2	FINALIZADO	\N	1	2026-12-10 22:34:50.987768	2026-12-10 22:41:38.695409
8	Torneo de Damas 10/12/2026 22:42	DAMAS	2	FINALIZADO	\N	1	2026-12-10 22:42:25.620292	2026-12-10 22:42:27.47436
9	Torneo de Ajedrez 10/12/2026 22:42	AJEDREZ	2	FINALIZADO	\N	1	2026-12-10 22:42:33.511945	2026-12-10 22:42:43.616918
10	Torneo de Ajedrez 11/12/2026 13:01	AJEDREZ	2	FINALIZADO	\N	1	2026-12-11 13:01:07.464899	2026-12-11 13:01:20.711179
11	Torneo de Damas 11/12/2026 22:42	DAMAS	2	FINALIZADO	\N	1	2026-12-11 22:42:49.585602	2026-12-11 22:43:17.587227
12	Torneo de Ajedrez 11/12/2026 23:29	AJEDREZ	2	FINALIZADO	\N	1	2026-12-11 23:29:45.995783	2026-12-11 23:30:15.462653
\.


--
-- TOC entry 5066 (class 0 OID 18071)
-- Dependencies: 220
-- Data for Name: usuarios; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.usuarios (id_usuario, username, password_hash, rol, en_linea, fecha_registro) FROM stdin;
2	emanuel	pbkdf2$120000$dtdi6OCxJo+fafNvHx/CIQ==$aS0q78zyIR6REMRLcWdec+a+bPgMKXHyY6DwQ+lOCeo=	JUGADOR	f	2026-12-10 01:05:08.972525
1	brayan	pbkdf2$120000$JLgZAU2PsCLBEiUJZWlESg==$BpjkYrks30LrytuAGs0H3AEftwppMy+1Jd8rXFOYEvA=	ADMIN	t	2026-12-10 01:04:48.082035
3	jonathan	pbkdf2$120000$RlpdLULhAmVA0gGXKFO5qg==$MqPtlDZVDUZHEFEk25iPHLX5soGFl3W44KWpD5SrwbY=	JUGADOR	t	2026-12-10 01:05:51.592343
\.


--
-- TOC entry 5080 (class 0 OID 0)
-- Dependencies: 223
-- Name: partidas_id_partida_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.partidas_id_partida_seq', 12, true);


--
-- TOC entry 5081 (class 0 OID 0)
-- Dependencies: 221
-- Name: torneos_id_torneo_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.torneos_id_torneo_seq', 12, true);


--
-- TOC entry 5082 (class 0 OID 0)
-- Dependencies: 219
-- Name: usuarios_id_usuario_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.usuarios_id_usuario_seq', 3, true);


--
-- TOC entry 4910 (class 2606 OID 18158)
-- Name: partida_jugadores partida_jugadores_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.partida_jugadores
    ADD CONSTRAINT partida_jugadores_pkey PRIMARY KEY (id_partida, id_usuario);


--
-- TOC entry 4905 (class 2606 OID 18135)
-- Name: partidas partidas_codigo_sala_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.partidas
    ADD CONSTRAINT partidas_codigo_sala_key UNIQUE (codigo_sala);


--
-- TOC entry 4907 (class 2606 OID 18133)
-- Name: partidas partidas_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.partidas
    ADD CONSTRAINT partidas_pkey PRIMARY KEY (id_partida);


--
-- TOC entry 4902 (class 2606 OID 18107)
-- Name: torneos torneos_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.torneos
    ADD CONSTRAINT torneos_pkey PRIMARY KEY (id_torneo);


--
-- TOC entry 4897 (class 2606 OID 18086)
-- Name: usuarios usuarios_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.usuarios
    ADD CONSTRAINT usuarios_pkey PRIMARY KEY (id_usuario);


--
-- TOC entry 4899 (class 2606 OID 18088)
-- Name: usuarios usuarios_username_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.usuarios
    ADD CONSTRAINT usuarios_username_key UNIQUE (username);


--
-- TOC entry 4908 (class 1259 OID 18170)
-- Name: idx_partida_jugadores_usuario; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_partida_jugadores_usuario ON public.partida_jugadores USING btree (id_usuario);


--
-- TOC entry 4903 (class 1259 OID 18169)
-- Name: idx_partidas_torneo; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_partidas_torneo ON public.partidas USING btree (id_torneo);


--
-- TOC entry 4900 (class 1259 OID 18171)
-- Name: idx_torneos_campeon; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_torneos_campeon ON public.torneos USING btree (id_campeon);


--
-- TOC entry 4915 (class 2606 OID 18159)
-- Name: partida_jugadores partida_jugadores_id_partida_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.partida_jugadores
    ADD CONSTRAINT partida_jugadores_id_partida_fkey FOREIGN KEY (id_partida) REFERENCES public.partidas(id_partida) ON DELETE CASCADE;


--
-- TOC entry 4916 (class 2606 OID 18164)
-- Name: partida_jugadores partida_jugadores_id_usuario_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.partida_jugadores
    ADD CONSTRAINT partida_jugadores_id_usuario_fkey FOREIGN KEY (id_usuario) REFERENCES public.usuarios(id_usuario) ON DELETE CASCADE;


--
-- TOC entry 4913 (class 2606 OID 18141)
-- Name: partidas partidas_id_ganador_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.partidas
    ADD CONSTRAINT partidas_id_ganador_fkey FOREIGN KEY (id_ganador) REFERENCES public.usuarios(id_usuario) ON DELETE SET NULL;


--
-- TOC entry 4914 (class 2606 OID 18136)
-- Name: partidas partidas_id_torneo_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.partidas
    ADD CONSTRAINT partidas_id_torneo_fkey FOREIGN KEY (id_torneo) REFERENCES public.torneos(id_torneo) ON DELETE CASCADE;


--
-- TOC entry 4911 (class 2606 OID 18108)
-- Name: torneos torneos_id_admin_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.torneos
    ADD CONSTRAINT torneos_id_admin_fkey FOREIGN KEY (id_admin) REFERENCES public.usuarios(id_usuario) ON DELETE SET NULL;


--
-- TOC entry 4912 (class 2606 OID 18113)
-- Name: torneos torneos_id_campeon_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.torneos
    ADD CONSTRAINT torneos_id_campeon_fkey FOREIGN KEY (id_campeon) REFERENCES public.usuarios(id_usuario) ON DELETE SET NULL;


-- Completed on 2026-12-11 23:34:59

--
-- PostgreSQL database dump complete
--
