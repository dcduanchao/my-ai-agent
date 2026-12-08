package com.dc.rag.controller;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import org.springframework.ai.embedding.*;
import org.springframework.ai.ollama.api.OllamaEmbeddingOptions;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/embed")

public class EmbeddingController {

    private  final  EmbeddingModel embeddingModel;

    public EmbeddingController(   @Qualifier("ollamaEmbeddingModel") EmbeddingModel embeddingModel) {
        this.embeddingModel=embeddingModel;
    }

    @PostMapping("/call")
    public EmbeddingResponse call(@RequestBody String body){
        JSONObject jsonObject = JSON.parseObject(body);
        List<String> content = jsonObject.getJSONArray("content").toJavaList(String.class);
        EmbeddingRequest request = new EmbeddingRequest(content,
//                null
                EmbeddingOptions.builder()
                        .dimensions(1024) //切块
                        .build()
        );//默认使用配置 如指定OllamaEmbeddingOptions.builder().model("bge-m3").build()
        EmbeddingResponse call = this.embeddingModel.call(request);
        return call;

    }
    @PostMapping("/call1")
    public EmbeddingResponse cal1l(@RequestBody String body){
        JSONObject jsonObject = JSON.parseObject(body);
        List<String> content = jsonObject.getJSONArray("content").toJavaList(String.class);

        EmbeddingResponse call = this.embeddingModel.embedForResponse(content);
        return call;

    }

    @PostMapping("/call2")
    public  List<float[]> cal12(@RequestBody String body){
        JSONObject jsonObject = JSON.parseObject(body);
        List<String> content = jsonObject.getJSONArray("content").toJavaList(String.class);
        List<float[]> embed = this.embeddingModel.embed(content);
        return embed;

    }

    @PostMapping("/call3")
    public  List<float[]> cal13(@RequestBody String body){
        JSONObject jsonObject = JSON.parseObject(body);
        List<String> content = jsonObject.getJSONArray("content").toJavaList(String.class);
        int dimensions = this.embeddingModel.dimensions();
        System.out.println("sssssssss"+dimensions);
        List<float[]> embed = this.embeddingModel.embed(content);
        return embed;

    }

}
