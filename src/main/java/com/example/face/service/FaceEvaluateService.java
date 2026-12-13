package com.example.face.service;

import com.example.face.entity.FaceEvaluate;
import com.example.face.repository.FaceEvaluateRepository;
import com.example.face.service.OpenAIService;
import lombok.extern.slf4j.Slf4j;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.stream.Collectors;

@Service
@Slf4j
public class FaceEvaluateService {

    @Autowired
    private OpenAIService openAIService;

    @Autowired
    private FaceEvaluateRepository faceEvaluateRepository;

    private static final int IMAGE_TOKEN_COST_LOW = 85;

    public List<String> evaluateImages(List<MultipartFile> images) throws IOException {
        return images.stream().map(image -> {
            try {
                byte[] imageData = image.getBytes();
                String response = openAIService.processRequestWithImage(imageData);

                // OpenAI 가 error 를 주면 그 메시지를 그대로 화면에 넘김
                JSONObject jsonObject = new JSONObject(response);
                if (jsonObject.has("error")) {
                    String errorMessage = jsonObject.getString("error");
                    log.warn("🚨 OpenAI API 에러 발생: " + errorMessage);
                    return "{\"error\": \"" + errorMessage + "\"}";
                }

                return response;
            } catch (IOException e) {
                log.error("이미지 처리 중 오류 발생", e);
                return "{\"error\": \"internal_server_error\"}";
            }
        }).collect(Collectors.toList());
    }



    @Async
    public void updateRemainingBalanceAsync(List<String> evaluations) {
        BigDecimal usageCost = calculateUsageCost(evaluations);
        updateRemainingBalance(usageCost);
    }

    // 토큰 사용량으로 OpenAI 사용료를 계산함
    private BigDecimal calculateUsageCost(List<String> evaluations) {
        BigDecimal totalCost = BigDecimal.ZERO;

        for (String evaluation : evaluations) {
            JSONObject jsonObject = new JSONObject(evaluation);
            JSONObject usage = jsonObject.getJSONObject("usage");

            int promptTokens = usage.getInt("prompt_tokens");
            int completionTokens = usage.getInt("completion_tokens");

            BigDecimal inputCost = new BigDecimal(promptTokens)
                    .divide(new BigDecimal(1_000_000), 10, RoundingMode.HALF_UP)
                    .multiply(new BigDecimal("0.15"))
                    .setScale(5, RoundingMode.HALF_UP);
            log.info("Input Cost (prompt tokens): {}", inputCost);

            BigDecimal outputCost = new BigDecimal(completionTokens)
                    .divide(new BigDecimal(1_000_000), 10, RoundingMode.HALF_UP)
                    .multiply(new BigDecimal("0.60"))
                    .setScale(5, RoundingMode.HALF_UP);
            log.info("Output Cost (completion tokens): {}", outputCost);

            totalCost = totalCost.add(inputCost).add(outputCost).setScale(5, RoundingMode.HALF_UP);
        }

        // 이미지 비용 추가 (low 모드로 가정하여 85 토큰으로 고정)
        BigDecimal imageCost = new BigDecimal(IMAGE_TOKEN_COST_LOW)
                .divide(new BigDecimal(1_000_000), 10, RoundingMode.HALF_UP)
                .multiply(new BigDecimal("0.15"))
                .setScale(5, RoundingMode.HALF_UP);
        log.info("Image Cost (low-res fixed 85 tokens): {}", imageCost);

        totalCost = totalCost.add(imageCost).setScale(5, RoundingMode.HALF_UP);
        log.info("Total Usage Cost Calculated (including low-res image cost): {}", totalCost);

        return totalCost;
    }

    // OpenAI 사용료만큼 남은 잔액을 깎음 (잔액 행은 하나뿐)
    public void updateRemainingBalance(BigDecimal usageCost) {
        FaceEvaluate faceEvaluate = faceEvaluateRepository.findAll().stream().findFirst().orElse(null);

        if (faceEvaluate != null) {
            BigDecimal currentBalance = faceEvaluate.getRemainingBalance();
            BigDecimal newBalance = currentBalance.subtract(usageCost).setScale(5, RoundingMode.HALF_UP);

            log.info("Current Balance: {}", currentBalance);
            log.info("Usage Cost: {}", usageCost);
            log.info("New Balance (to be updated): {}", newBalance);

            faceEvaluate.setRemainingBalance(newBalance);

            faceEvaluateRepository.save(faceEvaluate);
            log.info("Remaining balance updated successfully.");
        } else {
            log.warn("FaceEvaluate entity not found.");
        }
    }

    public BigDecimal getCurrentBalance() {
        return faceEvaluateRepository.findAll()
                .stream()
                .findFirst()
                .map(FaceEvaluate::getRemainingBalance)
                .orElse(BigDecimal.ZERO);
    }
}
